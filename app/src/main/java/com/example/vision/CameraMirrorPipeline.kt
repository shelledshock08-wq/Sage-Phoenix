package com.example.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.model.TrackedAnchorState
import com.example.model.TransformConfig
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min

/**
 * Unified CameraX + Dual ML Kit (Face Contours + Pose) + Low-Light Auto-Boost + MTF Compositor pipeline.
 * Uses native YUV_420_888 high-resolution CameraX frames (avoiding low-res RGBA fallback on emulators)
 * and supports both live camera streaming and real-time interactive re-rendering on a picked photo.
 */
class CameraMirrorPipeline(
    private val context: Context,
    private val onFrameRendered: (Bitmap, TrackedAnchorState) -> Unit,
    private val onCameraError: (String) -> Unit
) {

    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val tracker = PersistentAnchorTracker()
    private val warpEngine = MtfBodyWarpEngine()
    private val renderer = HairAndMakeupRenderer()

    private val configRef = AtomicReference(TransformConfig())
    private val bypassFilterRef = AtomicBoolean(false)
    private val isFrontCameraRef = AtomicBoolean(true)
    private val mlBusy = AtomicBoolean(false)
    private val latestFace = AtomicReference<Face?>(null)
    private val latestPose = AtomicReference<Pose?>(null)
    private val videoFrameSinkRef = AtomicReference<((Bitmap) -> Unit)?>(null)
    private val latestCompositedRef = AtomicReference<Bitmap?>(null)

    // Static photo test mode (zero-permission PickVisualMedia)
    private val staticPhotoSourceRef = AtomicReference<Bitmap?>(null)
    private val staticAnchorRef = AtomicReference<TrackedAnchorState?>(null)

    private var cameraProvider: ProcessCameraProvider? = null
    private var activeCamera: Camera? = null
    private var frameCounter = 0L
    private var currentExposureBoost = 0
    @Volatile private var latestAmbientLuma = 0.5f

    private val lowLightPaint = Paint().apply {
        colorFilter = ColorMatrixColorFilter(
            ColorMatrix(
                floatArrayOf(
                    1.55f, 0f, 0f, 0f, 24f,
                    0f, 1.55f, 0f, 0f, 24f,
                    0f, 0f, 1.55f, 0f, 24f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    private val faceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setMinFaceSize(0.06f) // Locks even at full-body mirror distance
            .enableTracking()
            .build()
    )

    private val poseDetector = PoseDetection.getClient(
        PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
            .build()
    )

    fun updateConfig(config: TransformConfig) {
        configRef.set(config)
        if (staticPhotoSourceRef.get() != null) {
            rerenderStaticPhoto()
        }
    }

    fun setBypassFilter(bypass: Boolean) {
        bypassFilterRef.set(bypass)
        if (staticPhotoSourceRef.get() != null) {
            rerenderStaticPhoto()
        }
    }

    fun setVideoFrameSink(sink: ((Bitmap) -> Unit)?) {
        videoFrameSinkRef.set(sink)
    }

    fun getLatestSnapshotCopy(): Bitmap? {
        val src = latestCompositedRef.get() ?: return null
        if (src.isRecycled) return null
        return src.copy(Bitmap.Config.ARGB_8888, false)
    }

    fun loadStaticPhoto(source: Bitmap) {
        val maxDim = 1080
        val scale = min(1f, maxDim.toFloat() / max(source.width, source.height).toFloat())
        val scaled = if (scale < 0.99f) {
            Bitmap.createScaledBitmap(
                source,
                (source.width * scale).toInt().coerceAtLeast(64),
                (source.height * scale).toInt().coerceAtLeast(64),
                true
            )
        } else {
            source.copy(Bitmap.Config.ARGB_8888, false)
        }

        staticPhotoSourceRef.set(scaled)
        staticAnchorRef.set(null)
        tracker.reset()

        val luma = estimateFrameLuma(scaled)
        latestAmbientLuma = luma
        tracker.updateAmbientLuma(luma)

        val inputImage = InputImage.fromBitmap(scaled, 0)
        val faceTask = faceDetector.process(inputImage)
        val poseTask = poseDetector.process(inputImage)

        faceTask.addOnCompleteListener(cameraExecutor) { fRes ->
            val detectedFace = if (fRes.isSuccessful) {
                fRes.result?.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
            } else null

            poseTask.addOnCompleteListener(cameraExecutor) { pRes ->
                val detectedPose = if (pRes.isSuccessful) pRes.result else null
                // Run tracker twice to settle smoothed anchors cleanly on static photo
                tracker.update(detectedFace, detectedPose, scaled.width, scaled.height, mirrorX = false)
                val settled = tracker.update(detectedFace, detectedPose, scaled.width, scaled.height, mirrorX = false)
                staticAnchorRef.set(settled)
                rerenderStaticPhoto()
            }
        }
    }

    fun clearStaticPhoto() {
        staticPhotoSourceRef.set(null)
        staticAnchorRef.set(null)
        tracker.reset()
    }

    private fun rerenderStaticPhoto() {
        val src = staticPhotoSourceRef.get() ?: return
        val anchor = staticAnchorRef.get() ?: TrackedAnchorState()
        cameraExecutor.execute {
            try {
                val outBmp = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(outBmp)
                if (bypassFilterRef.get()) {
                    canvas.drawBitmap(src, 0f, 0f, null)
                } else {
                    val cfg = configRef.get()
                    warpEngine.drawWarpedFrame(canvas, src, anchor, cfg.body)
                    renderer.renderAllLayers(canvas, outBmp, anchor, cfg)
                }
                latestCompositedRef.set(outBmp)
                onFrameRendered(outBmp, anchor)
            } catch (_: Throwable) {
            }
        }
    }

    fun start(lifecycleOwner: LifecycleOwner, useFrontCamera: Boolean) {
        isFrontCameraRef.set(useFrontCamera)
        tracker.reset()
        latestFace.set(null)
        latestPose.set(null)

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                bindUseCases(provider, lifecycleOwner, useFrontCamera)
            } catch (t: Throwable) {
                onCameraError("Unable to open camera: ${t.localizedMessage ?: "unknown error"}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun bindUseCases(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        useFrontCamera: Boolean
    ) {
        provider.unbindAll()

        // Landscape sensor dimensions + native YUV_420_888 ensures crisp HD frames on phones & emulators
        val resolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(960, 720),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
            .build()

        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()

        analysis.setAnalyzer(cameraExecutor) { imageProxy ->
            processFrame(imageProxy)
        }

        val preferred = if (useFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }

        val selector = when {
            provider.hasCamera(preferred) -> preferred
            provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> {
                isFrontCameraRef.set(false)
                CameraSelector.DEFAULT_BACK_CAMERA
            }
            provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> {
                isFrontCameraRef.set(true)
                CameraSelector.DEFAULT_FRONT_CAMERA
            }
            else -> {
                onCameraError("No camera hardware detected on this device.")
                return
            }
        }

        try {
            activeCamera = provider.bindToLifecycle(lifecycleOwner, selector, analysis)
        } catch (t: Throwable) {
            onCameraError("Camera binding failed: ${t.localizedMessage ?: "unknown error"}")
        }
    }

    private fun processFrame(imageProxy: ImageProxy) {
        try {
            // Skip live camera frames while viewing a picked photo
            if (staticPhotoSourceRef.get() != null) return

            val rawBitmap = imageProxy.toBitmap()
            val rotation = imageProxy.imageInfo.rotationDegrees
            val mirror = isFrontCameraRef.get()
            val oriented = orientAndMirror(rawBitmap, rotation, mirror)

            frameCounter++
            if (frameCounter % 6L == 0L) {
                val luma = estimateFrameLuma(oriented)
                latestAmbientLuma = luma
                tracker.updateAmbientLuma(luma)
                adjustExposureForLowLight(luma)
            }

            // Trigger async hybrid Face + Pose inference on a dedicated immutable ML bitmap
            if (mlBusy.compareAndSet(false, true)) {
                val mlBitmap = prepareMlInputBitmap(oriented)
                val inputImage = InputImage.fromBitmap(mlBitmap, 0)

                val faceTask = faceDetector.process(inputImage)
                val poseTask = poseDetector.process(inputImage)

                faceTask.addOnCompleteListener(cameraExecutor) { fRes ->
                    if (fRes.isSuccessful) {
                        val faces = fRes.result
                        latestFace.set(faces?.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() })
                    }
                    poseTask.addOnCompleteListener(cameraExecutor) { pRes ->
                        if (pRes.isSuccessful) {
                            latestPose.set(pRes.result)
                        }
                        mlBusy.set(false)
                    }
                }
            }

            // Update persistent tracker with latest hybrid ML observations
            val anchor = tracker.update(
                face = latestFace.get(),
                pose = latestPose.get(),
                imageWidth = oriented.width,
                imageHeight = oriented.height,
                mirrorX = false
            )

            // Allocate a fresh Bitmap per frame and never mutate or recycle it after publishing to HWUI
            val outBmp = Bitmap.createBitmap(oriented.width, oriented.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(outBmp)
            if (bypassFilterRef.get()) {
                canvas.drawBitmap(oriented, 0f, 0f, null)
            } else {
                val cfg = configRef.get()
                warpEngine.drawWarpedFrame(canvas, oriented, anchor, cfg.body)
                renderer.renderAllLayers(canvas, outBmp, anchor, cfg)
            }

            latestCompositedRef.set(outBmp)
            videoFrameSinkRef.get()?.invoke(outBmp)
            onFrameRendered(outBmp, anchor)
        } catch (_: Throwable) {
            // Keep stream resilient even if an individual frame drops
        } finally {
            imageProxy.close()
        }
    }

    private fun prepareMlInputBitmap(oriented: Bitmap): Bitmap {
        val copy = Bitmap.createBitmap(oriented.width, oriented.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(copy)
        if (latestAmbientLuma < 0.30f) {
            c.drawBitmap(oriented, 0f, 0f, lowLightPaint)
        } else {
            c.drawBitmap(oriented, 0f, 0f, null)
        }
        return copy
    }

    private fun orientAndMirror(src: Bitmap, rotationDegrees: Int, mirrorX: Boolean): Bitmap {
        if (rotationDegrees == 0 && !mirrorX) return src
        val matrix = Matrix()
        if (rotationDegrees != 0) {
            matrix.postRotate(rotationDegrees.toFloat())
        }
        if (mirrorX) {
            matrix.postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    private fun estimateFrameLuma(bitmap: Bitmap): Float {
        val stepX = max(1, bitmap.width / 16)
        val stepY = max(1, bitmap.height / 16)
        var sum = 0f
        var count = 0
        var y = stepY / 2
        while (y < bitmap.height) {
            var x = stepX / 2
            while (x < bitmap.width) {
                val p = bitmap.getPixel(x, y)
                sum += (0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)) / 255f
                count++
                x += stepX
            }
            y += stepY
        }
        return if (count == 0) 0.5f else (sum / count).coerceIn(0f, 1f)
    }

    private fun adjustExposureForLowLight(luma: Float) {
        val cam = activeCamera ?: return
        val state = cam.cameraInfo.exposureState
        if (!state.isExposureCompensationSupported) return
        val range = state.exposureCompensationRange
        val desired = when {
            luma < 0.20f -> min(range.upper, max(2, range.upper / 2))
            luma < 0.32f -> min(range.upper, max(1, range.upper / 4))
            else -> 0
        }
        if (desired != currentExposureBoost) {
            currentExposureBoost = desired
            cam.cameraControl.setExposureCompensationIndex(desired)
        }
    }

    fun stop() {
        try {
            cameraProvider?.unbindAll()
        } catch (_: Throwable) {
        }
        activeCamera = null
    }

    fun release() {
        stop()
        try {
            faceDetector.close()
            poseDetector.close()
        } catch (_: Throwable) {
        }
        cameraExecutor.shutdown()
    }
}
