package com.example.vision

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.Shader
import com.example.model.BodyConfig
import com.example.model.HairConfig
import com.example.model.MakeupConfig
import com.example.model.SkinHairRemovalConfig
import com.example.model.TrackedAnchorState
import com.example.model.TransformConfig
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Unified MTF visual transformation compositor:
 * 1. Full facial & body hair erasure (beard/mustache shadow cancellation + neck/chest/arm smooth skin)
 * 2. Layered back medium-long hair (adapts to head turns & back-of-head angles)
 * 3. Subtle lighting-matched bust, waist, and hip contour shading
 * 4. Contour-locked feminine makeup (arched brows, winged liner, lashes, blush, glossy lips, skin glow)
 * 5. Flowing front medium-long hair with crown volume, face-framing waves, sheen ribbons, and sway physics
 */
class HairAndMakeupRenderer {

    private val skinPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val neutralizerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hairPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hairHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val makeupPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val contourPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var smoothedSkinR = 224f
    private var smoothedSkinG = 184f
    private var smoothedSkinB = 160f

    fun renderAllLayers(
        canvas: Canvas,
        warpedSource: Bitmap,
        anchor: TrackedAnchorState,
        config: TransformConfig
    ) {
        if (!anchor.hasLock || anchor.confidence < 0.1f) return

        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        val lumaFactor = (0.58f + anchor.ambientLuma * 0.52f).coerceIn(0.45f, 1.08f)

        // Sample clean reference skin tone dynamically from forehead/upper cheeks
        sampleCleanSkinTone(warpedSource, anchor)

        // Layer 1: Complete facial & body hair removal (beard/stubble + neck/chest/arms)
        renderFacialAndBodyHairRemoval(canvas, warpedSource, anchor, config.skin, w, h)

        // Layer 2: Back cascading medium-long hair behind shoulders & neck
        if (config.hair.enabled) {
            renderBackHair(canvas, anchor, config.hair, lumaFactor, w, h)
        }

        // Layer 3: Subtle anatomical feminine chest, collarbone, waist, and hip lighting contour
        if (config.body.enabled) {
            renderBodyContourShading(canvas, anchor, config.body, lumaFactor, w, h)
        }

        // Layer 4: Contour-locked feminine makeup (smoothly feathers out as head turns past 50 deg)
        if (config.makeup.enabled && anchor.faceVisibility > 0.04f) {
            renderMakeup(canvas, anchor, config.makeup, lumaFactor, w, h)
        }

        // Layer 5: Front crown, face-framing waves & cascading medium-long hair locks
        if (config.hair.enabled) {
            renderFrontHair(canvas, anchor, config.hair, lumaFactor, w, h)
        }
    }

    private fun sampleCleanSkinTone(bitmap: Bitmap, anchor: TrackedAnchorState) {
        val bw = bitmap.width
        val bh = bitmap.height
        if (bw < 16 || bh < 16) return

        val cx = (anchor.headCenter.x * bw).toInt()
        val cy = ((anchor.headCenter.y - anchor.headRadiusY * 0.42f) * bh).toInt() // forehead sample
        val leftX = ((anchor.headCenter.x - anchor.headRadiusX * 0.36f) * bw).toInt()
        val rightX = ((anchor.headCenter.x + anchor.headRadiusX * 0.36f) * bw).toInt()
        val cheekY = ((anchor.headCenter.y - anchor.headRadiusY * 0.02f) * bh).toInt()

        val samplePts = listOf(cx to cy, leftX to cheekY, rightX to cheekY)
        var rSum = 0f
        var gSum = 0f
        var bSum = 0f
        var count = 0

        for ((sx, sy) in samplePts) {
            if (sx in 2 until bw - 2 && sy in 2 until bh - 2) {
                val pixel = bitmap.getPixel(sx, sy)
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                if (isSkinChroma(r, g, b)) {
                    rSum += r
                    gSum += g
                    bSum += b
                    count++
                }
            }
        }

        if (count > 0) {
            smoothedSkinR = smoothedSkinR * 0.84f + (rSum / count) * 0.16f
            smoothedSkinG = smoothedSkinG * 0.84f + (gSum / count) * 0.16f
            smoothedSkinB = smoothedSkinB * 0.84f + (bSum / count) * 0.16f
        }
    }

    private fun renderFacialAndBodyHairRemoval(
        canvas: Canvas,
        source: Bitmap,
        anchor: TrackedAnchorState,
        skin: SkinHairRemovalConfig,
        w: Float,
        h: Float
    ) {
        val conf = anchor.confidence
        val hcX = anchor.headCenter.x * w
        val hcY = anchor.headCenter.y * h
        val hrX = anchor.headRadiusX * w
        val hrY = anchor.headRadiusY * h

        val cleanSkinRgb = Color.rgb(
            (smoothedSkinR * 1.03f).toInt().coerceIn(45, 252),
            (smoothedSkinG * 1.01f).toInt().coerceIn(35, 244),
            (smoothedSkinB * 0.99f).toInt().coerceIn(30, 236)
        )

        // Warm peach-apricot color corrector specifically formulated to cancel cool blue/gray male stubble shadow
        val peachCorrectorRgb = Color.rgb(
            min(255, (smoothedSkinR * 1.12f + 16f).toInt()),
            min(245, (smoothedSkinG * 0.98f + 6f).toInt()),
            min(225, (smoothedSkinB * 0.84f).toInt())
        )

        // --- A. FACIAL HAIR, BEARD, MUSTACHE & STUBBLE ERASURE ---
        if (skin.facialHairRemoval > 0.02f) {
            val strength = skin.facialHairRemoval * conf * (0.35f + 0.65f * anchor.faceVisibility)
            val blurRadius = max(8f, hrX * 0.24f)

            // Build exact lower-face beard + mustache + jaw + chin path
            val beardPath = Path()
            if (anchor.faceOval.size >= 16 && anchor.faceVisibility > 0.2f) {
                // Take lower 60% of the face oval (cheeks -> jaw -> chin -> jaw -> cheek)
                val oval = anchor.faceOval
                val lowerPts = oval.filter { it.y >= anchor.headCenter.y + anchor.headRadiusY * 0.05f }
                if (lowerPts.size >= 5) {
                    val first = lowerPts.first()
                    beardPath.moveTo(first.x * w, first.y * h)
                    for (i in 1 until lowerPts.size) {
                        beardPath.lineTo(lowerPts[i].x * w, lowerPts[i].y * h)
                    }
                    beardPath.close()
                }
            }

            if (beardPath.isEmpty) {
                // Fallback anchored to head center when turned partially sideways or occluded
                beardPath.addOval(
                    hcX - hrX * 0.84f,
                    hcY + hrY * 0.06f,
                    hcX + hrX * 0.84f,
                    hcY + hrY * 1.06f,
                    Path.Direction.CW
                )
            }

            // Pass 1: Warm peach beard-shadow neutralizer (kills dark blue-ash stubble hue)
            if (skin.beardShadowCancel > 0.05f) {
                neutralizerPaint.reset()
                neutralizerPaint.isAntiAlias = true
                neutralizerPaint.style = Paint.Style.FILL
                neutralizerPaint.color = peachCorrectorRgb
                neutralizerPaint.alpha = (skin.beardShadowCancel * strength * 138f).toInt().coerceIn(0, 170)
                neutralizerPaint.maskFilter = BlurMaskFilter(blurRadius * 1.15f, BlurMaskFilter.Blur.NORMAL)
                canvas.drawPath(beardPath, neutralizerPaint)
            }

            // Pass 2: Smooth porcelain skin veil matched to clean upper-cheek skin tone
            skinPaint.reset()
            skinPaint.isAntiAlias = true
            skinPaint.style = Paint.Style.FILL
            skinPaint.color = cleanSkinRgb
            skinPaint.alpha = (strength * (135f + skin.porcelainSmoothness * 85f)).toInt().coerceIn(0, 224)
            skinPaint.maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)
            canvas.drawPath(beardPath, skinPaint)

            // Pass 3: Dedicated mustache & upper-lip smoothing pad + chin & upper neck/Adam's apple softener
            val upperLipY = if (anchor.upperLipTop.isNotEmpty()) {
                anchor.upperLipTop.map { it.y }.average().toFloat() * h - hrY * 0.07f
            } else {
                hcY + hrY * 0.36f
            }
            val mustacheW = hrX * 0.44f
            val mustacheH = hrY * 0.14f
            skinPaint.alpha = (strength * 208f).toInt().coerceIn(0, 226)
            skinPaint.maskFilter = BlurMaskFilter(max(6f, hrX * 0.14f), BlurMaskFilter.Blur.NORMAL)
            canvas.drawOval(
                hcX - mustacheW,
                upperLipY - mustacheH,
                hcX + mustacheW,
                upperLipY + mustacheH * 0.85f,
                skinPaint
            )

            // Smooth chin & Adam's apple / upper neck zone
            val neckY = hcY + hrY * 1.24f
            skinPaint.alpha = (strength * 185f).toInt().coerceIn(0, 210)
            skinPaint.maskFilter = BlurMaskFilter(max(10f, hrX * 0.28f), BlurMaskFilter.Blur.NORMAL)
            canvas.drawOval(
                hcX - hrX * 0.62f,
                hcY + hrY * 0.68f,
                hcX + hrX * 0.62f,
                neckY + hrY * 0.34f,
                skinPaint
            )
        }

        // --- B. BODY HAIR REMOVAL (NECK, CHEST, COLLARBONE, SHOULDERS & ARMS) ---
        if (skin.bodyHairRemoval > 0.02f && anchor.hasBodyPose) {
            val lSh = anchor.leftShoulder
            val rSh = anchor.rightShoulder
            if (lSh != null && rSh != null) {
                val shCenterX = ((lSh.x + rSh.x) * 0.5f) * w
                val shCenterY = ((lSh.y + rSh.y) * 0.5f) * h
                val shSpan = max(hrX * 2.0f, abs(rSh.x - lSh.x) * w)
                val bodyAlpha = (skin.bodyHairRemoval * conf * 185f).toInt().coerceIn(0, 205)

                // Check chest/décolletage center pixel for skin tone so we erase chest hair without painting over shirts!
                val chestSampleX = shCenterX.toInt()
                val chestSampleY = (shCenterY + shSpan * 0.24f).toInt()
                if (isRegionSkin(source, chestSampleX, chestSampleY, w, h)) {
                    val chestSkinRgb = sampleLocalSkinColor(source, chestSampleX, chestSampleY, cleanSkinRgb, w, h)
                    skinPaint.reset()
                    skinPaint.isAntiAlias = true
                    skinPaint.style = Paint.Style.FILL
                    skinPaint.color = chestSkinRgb
                    skinPaint.alpha = bodyAlpha
                    skinPaint.maskFilter = BlurMaskFilter(max(14f, shSpan * 0.18f), BlurMaskFilter.Blur.NORMAL)
                    canvas.drawOval(
                        shCenterX - shSpan * 0.44f,
                        shCenterY - shSpan * 0.08f,
                        shCenterX + shSpan * 0.44f,
                        shCenterY + shSpan * 0.54f,
                        skinPaint
                    )
                }

                // Smooth visible upper/lower arms only where bare skin is detected (erases arm hair)
                smoothArmSegmentIfSkin(canvas, source, lSh, anchor.leftElbow, shSpan * 0.14f, cleanSkinRgb, bodyAlpha, w, h)
                smoothArmSegmentIfSkin(canvas, source, anchor.leftElbow, anchor.leftWrist, shSpan * 0.11f, cleanSkinRgb, bodyAlpha, w, h)
                smoothArmSegmentIfSkin(canvas, source, rSh, anchor.rightElbow, shSpan * 0.14f, cleanSkinRgb, bodyAlpha, w, h)
                smoothArmSegmentIfSkin(canvas, source, anchor.rightElbow, anchor.rightWrist, shSpan * 0.11f, cleanSkinRgb, bodyAlpha, w, h)
            }
        }
    }

    private fun smoothArmSegmentIfSkin(
        canvas: Canvas,
        source: Bitmap,
        a: PointF?,
        b: PointF?,
        thickness: Float,
        fallbackSkinRgb: Int,
        alpha: Int,
        w: Float,
        h: Float
    ) {
        if (a == null || b == null) return
        val midX = ((a.x + b.x) * 0.5f * w).toInt()
        val midY = ((a.y + b.y) * 0.5f * h).toInt()
        if (!isRegionSkin(source, midX, midY, w, h)) return

        val armColor = sampleLocalSkinColor(source, midX, midY, fallbackSkinRgb, w, h)
        skinPaint.reset()
        skinPaint.isAntiAlias = true
        skinPaint.style = Paint.Style.STROKE
        skinPaint.strokeCap = Paint.Cap.ROUND
        skinPaint.strokeWidth = max(14f, thickness)
        skinPaint.color = armColor
        skinPaint.alpha = (alpha * 0.85f).toInt()
        skinPaint.maskFilter = BlurMaskFilter(max(10f, thickness * 0.55f), BlurMaskFilter.Blur.NORMAL)
        canvas.drawLine(a.x * w, a.y * h, b.x * w, b.y * h, skinPaint)
    }

    private fun renderBackHair(
        canvas: Canvas,
        anchor: TrackedAnchorState,
        hair: HairConfig,
        lumaFactor: Float,
        w: Float,
        h: Float
    ) {
        val hcX = anchor.headCenter.x * w
        val hcY = anchor.headCenter.y * h
        val hrX = anchor.headRadiusX * w
        val hrY = anchor.headRadiusY * h
        val swayPx = anchor.hairSwayOffset * w * 1.4f

        val baseColor = scaleColorLuminance(hair.colorArgb, lumaFactor * 0.78f)
        val deepColor = scaleColorLuminance(hair.colorArgb, lumaFactor * 0.45f)
        val sheenColor = scaleColorLuminance(hair.highlightArgb, lumaFactor * 0.85f)

        val vol = 0.85f + hair.volume * 0.55f
        val hairBottomY = hcY + hrY * (1.85f + hair.length * 2.15f)
        val topCrownY = hcY - hrY * (1.28f + hair.volume * 0.24f)
        val shoulderFlareW = hrX * (1.65f + hair.volume * 0.62f)
        val waveAmp = hrX * 0.18f * hair.waveIntensity

        val save = canvas.save()
        canvas.rotate(anchor.headRollDeg * 0.65f, hcX, hcY)

        val backPath = Path().apply {
            moveTo(hcX - hrX * 1.15f * vol, hcY - hrY * 0.45f)
            // Crown dome
            cubicTo(
                hcX - hrX * 1.18f * vol, topCrownY,
                hcX + hrX * 1.18f * vol, topCrownY,
                hcX + hrX * 1.15f * vol, hcY - hrY * 0.45f
            )
            // Right cascading medium-long wave
            cubicTo(
                hcX + shoulderFlareW + waveAmp + swayPx * 0.4f, hcY + hrY * 0.55f,
                hcX + shoulderFlareW * 0.92f - waveAmp + swayPx * 0.9f, hcY + hrY * 1.45f,
                hcX + shoulderFlareW * 0.86f + swayPx * 1.2f, hairBottomY
            )
            // Feathered layered hem across the shoulders/back
            cubicTo(
                hcX + shoulderFlareW * 0.35f + swayPx, hairBottomY + hrY * 0.24f,
                hcX - shoulderFlareW * 0.35f + swayPx, hairBottomY + hrY * 0.24f,
                hcX - shoulderFlareW * 0.86f + swayPx * 1.2f, hairBottomY
            )
            // Left cascading medium-long wave
            cubicTo(
                hcX - shoulderFlareW * 0.92f + waveAmp + swayPx * 0.9f, hcY + hrY * 1.45f,
                hcX - shoulderFlareW - waveAmp + swayPx * 0.4f, hcY + hrY * 0.55f,
                hcX - hrX * 1.15f * vol, hcY - hrY * 0.45f
            )
            close()
        }

        // Soft shadow falloff behind shoulders
        hairPaint.reset()
        hairPaint.isAntiAlias = true
        hairPaint.style = Paint.Style.FILL
        hairPaint.color = deepColor
        hairPaint.alpha = (210 * anchor.confidence).toInt()
        hairPaint.maskFilter = BlurMaskFilter(max(10f, hrX * 0.16f), BlurMaskFilter.Blur.NORMAL)
        canvas.drawPath(backPath, hairPaint)

        // Rich dimensional base fill
        hairPaint.maskFilter = null
        hairPaint.alpha = (244 * anchor.confidence).toInt()
        hairPaint.shader = LinearGradient(
            hcX, topCrownY, hcX + swayPx, hairBottomY,
            intArrayOf(baseColor, sheenColor, baseColor, deepColor),
            floatArrayOf(0f, 0.28f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(backPath, hairPaint)

        // When turning head sideways/away (faceVisibility drops), render full flowing back-of-head silk strands!
        val turnCoverage = (1f - anchor.faceVisibility).coerceIn(0f, 1f)
        if (turnCoverage > 0.12f) {
            hairHighlightPaint.reset()
            hairHighlightPaint.isAntiAlias = true
            hairHighlightPaint.style = Paint.Style.STROKE
            hairHighlightPaint.strokeCap = Paint.Cap.ROUND
            hairHighlightPaint.strokeWidth = max(3f, hrX * 0.08f)
            hairHighlightPaint.color = sheenColor
            hairHighlightPaint.alpha = (turnCoverage * 110f * anchor.confidence).toInt()

            for (i in -4..4) {
                val frac = i / 4.5f
                val strandPath = Path().apply {
                    moveTo(hcX + frac * hrX * 0.55f, topCrownY + hrY * 0.18f)
                    cubicTo(
                        hcX + frac * shoulderFlareW * 0.72f + waveAmp * sin(i.toFloat()),
                        hcY + hrY * 0.6f,
                        hcX + frac * shoulderFlareW * 0.85f - waveAmp * cos(i.toFloat()) + swayPx * 0.7f,
                        hcY + hrY * 1.6f,
                        hcX + frac * shoulderFlareW * 0.74f + swayPx * 1.1f,
                        hairBottomY - hrY * 0.06f
                    )
                }
                canvas.drawPath(strandPath, hairHighlightPaint)
            }
        }

        canvas.restoreToCount(save)
    }

    private fun renderBodyContourShading(
        canvas: Canvas,
        anchor: TrackedAnchorState,
        body: BodyConfig,
        lumaFactor: Float,
        w: Float,
        h: Float
    ) {
        val lSh = anchor.leftShoulder ?: return
        val rSh = anchor.rightShoulder ?: return
        val lHip = anchor.leftHip ?: return
        val rHip = anchor.rightHip ?: return

        val shCenterX = ((lSh.x + rSh.x) * 0.5f) * w
        val shCenterY = ((lSh.y + rSh.y) * 0.5f) * h
        val shSpan = max(anchor.headRadiusX * w * 2.0f, abs(rSh.x - lSh.x) * w)
        val hipCenterX = ((lHip.x + rHip.x) * 0.5f) * w
        val hipY = ((lHip.y + rHip.y) * 0.5f) * h
        val torsoH = max(shSpan * 1.05f, hipY - shCenterY)

        val conf = anchor.confidence * lumaFactor.coerceIn(0.55f, 1f)

        // Subtle feminine bust curve soft-light highlight & natural under-curve shadow
        if (body.chestContour > 0.08f) {
            val chestY = shCenterY + torsoH * 0.31f
            val offsetX = shSpan * 0.21f
            val r = max(16f, shSpan * 0.22f)

            contourPaint.reset()
            contourPaint.isAntiAlias = true
            contourPaint.style = Paint.Style.FILL

            for (sign in listOf(-1f, 1f)) {
                val bx = shCenterX + sign * offsetX
                // Soft luminous upper-curve highlight
                contourPaint.shader = RadialGradient(
                    bx, chestY - r * 0.16f, r * 0.92f,
                    intArrayOf(
                        Color.argb((body.chestContour * 42f * conf).toInt().coerceIn(0, 62), 255, 244, 238),
                        Color.TRANSPARENT
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(bx, chestY - r * 0.16f, r * 0.92f, contourPaint)

                // Soft under-bust depth arc
                contourPaint.shader = null
                contourPaint.style = Paint.Style.STROKE
                contourPaint.strokeCap = Paint.Cap.ROUND
                contourPaint.strokeWidth = max(6f, r * 0.18f)
                contourPaint.color = Color.argb(
                    (body.chestContour * 44f * conf).toInt().coerceIn(0, 65),
                    38, 22, 28
                )
                contourPaint.maskFilter = BlurMaskFilter(max(8f, r * 0.24f), BlurMaskFilter.Blur.NORMAL)
                val arcPath = Path().apply {
                    moveTo(bx - r * 0.55f, chestY + r * 0.32f)
                    quadTo(bx, chestY + r * 0.64f, bx + r * 0.55f, chestY + r * 0.32f)
                }
                canvas.drawPath(arcPath, contourPaint)
                contourPaint.style = Paint.Style.FILL
                contourPaint.maskFilter = null
            }
        }

        // Subtle outer hip curve highlight when full torso / hips are visible
        if (body.hipCurveWidth > 0.1f && anchor.hasLowerBodyPose) {
            val hipSpan = max(shSpan * 0.58f, abs(rHip.x - lHip.x) * w)
            val rHipGlow = max(18f, shSpan * 0.24f)
            contourPaint.reset()
            contourPaint.isAntiAlias = true
            for (sign in listOf(-1f, 1f)) {
                val hx = hipCenterX + sign * hipSpan * 0.54f
                contourPaint.shader = RadialGradient(
                    hx, hipY + torsoH * 0.08f, rHipGlow,
                    intArrayOf(
                        Color.argb((body.hipCurveWidth * 30f * conf).toInt().coerceIn(0, 48), 255, 240, 236),
                        Color.TRANSPARENT
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(hx, hipY + torsoH * 0.08f, rHipGlow, contourPaint)
            }
        }
    }

    private fun renderMakeup(
        canvas: Canvas,
        anchor: TrackedAnchorState,
        makeup: MakeupConfig,
        lumaFactor: Float,
        w: Float,
        h: Float
    ) {
        val vis = (anchor.faceVisibility * anchor.confidence).coerceIn(0f, 1f)
        val hcX = anchor.headCenter.x * w
        val hcY = anchor.headCenter.y * h
        val hrX = anchor.headRadiusX * w
        val hrY = anchor.headRadiusY * h

        // 1. Soft porcelain skin luminance glow on forehead & cheekbones
        if (makeup.skinLuminance > 0.04f) {
            makeupPaint.reset()
            makeupPaint.isAntiAlias = true
            makeupPaint.shader = RadialGradient(
                hcX, hcY - hrY * 0.12f, hrX * 1.05f,
                intArrayOf(
                    Color.argb((makeup.skinLuminance * 48f * vis * lumaFactor).toInt().coerceIn(0, 68), 255, 238, 242),
                    Color.TRANSPARENT
                ),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(hcX, hcY - hrY * 0.12f, hrX * 1.05f, makeupPaint)
            makeupPaint.shader = null
        }

        // 2. Rosy feminine cheekbone blush
        if (makeup.blushIntensity > 0.04f) {
            val lCheek = anchor.leftCheek?.let { PointF(it.x * w, it.y * h) }
                ?: PointF(hcX - hrX * 0.46f, hcY + hrY * 0.10f)
            val rCheek = anchor.rightCheek?.let { PointF(it.x * w, it.y * h) }
                ?: PointF(hcX + hrX * 0.46f, hcY + hrY * 0.10f)
            val blushR = max(14f, hrX * 0.36f)
            val blushAlpha = (makeup.blushIntensity * 88f * vis * lumaFactor).toInt().coerceIn(0, 115)

            for (pt in listOf(lCheek, rCheek)) {
                makeupPaint.reset()
                makeupPaint.isAntiAlias = true
                makeupPaint.shader = RadialGradient(
                    pt.x, pt.y - hrY * 0.03f, blushR,
                    intArrayOf(
                        Color.argb(blushAlpha, 242, 112, 146),
                        Color.TRANSPARENT
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(pt.x, pt.y - hrY * 0.03f, blushR, makeupPaint)
            }
            makeupPaint.shader = null
        }

        // 3. Feminine Arched Brows (soft under-brow lift + sculpted arched brow line)
        if (makeup.browArchLift > 0.04f) {
            drawFeminineBrow(canvas, anchor.leftBrow, true, makeup.browArchLift * vis, hrX, w, h)
            drawFeminineBrow(canvas, anchor.rightBrow, false, makeup.browArchLift * vis, hrX, w, h)
        }

        // 4. Blended Eyeshadow, Winged Eyeliner & Full Curled Lashes
        if (makeup.eyeLinerAndLashes > 0.04f) {
            drawEyeGlam(canvas, anchor.leftEye, true, makeup.eyeLinerAndLashes * vis, lumaFactor, hrX, w, h)
            drawEyeGlam(canvas, anchor.rightEye, false, makeup.eyeLinerAndLashes * vis, lumaFactor, hrX, w, h)
        }

        // 5. Full Glossy/Satin Feminine Lips
        if (makeup.lipIntensity > 0.04f) {
            drawFeminineLips(canvas, anchor, makeup, vis, lumaFactor, hrX, w, h)
        }
    }

    private fun drawFeminineBrow(
        canvas: Canvas,
        browPts: List<PointF>,
        isLeft: Boolean,
        strength: Float,
        hrX: Float,
        w: Float,
        h: Float
    ) {
        if (browPts.size < 3) return
        val liftPx = hrX * 0.045f * strength
        val path = Path()
        browPts.forEachIndexed { i, pt ->
            val archBoost = if (i == browPts.size / 2 || i == (browPts.size * 2) / 3) liftPx * 1.45f else liftPx * 0.5f
            val x = pt.x * w
            val y = pt.y * h - archBoost
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }

        // Clean brow-bone highlight right beneath the arch to soften heavier male brow ridge
        makeupPaint.reset()
        makeupPaint.isAntiAlias = true
        makeupPaint.style = Paint.Style.STROKE
        makeupPaint.strokeCap = Paint.Cap.ROUND
        makeupPaint.strokeWidth = max(4f, hrX * 0.08f)
        makeupPaint.color = Color.argb(
            (strength * 95f).toInt().coerceIn(0, 120),
            (smoothedSkinR * 1.08f).toInt().coerceIn(80, 255),
            (smoothedSkinG * 1.06f).toInt().coerceIn(70, 250),
            (smoothedSkinB * 1.02f).toInt().coerceIn(60, 242)
        )
        makeupPaint.maskFilter = BlurMaskFilter(max(4f, hrX * 0.06f), BlurMaskFilter.Blur.NORMAL)
        canvas.save()
        canvas.translate(0f, hrX * 0.055f)
        canvas.drawPath(path, makeupPaint)
        canvas.restore()

        // Refined slender arched brow stroke
        makeupPaint.maskFilter = BlurMaskFilter(max(1.5f, hrX * 0.018f), BlurMaskFilter.Blur.NORMAL)
        makeupPaint.strokeWidth = max(2.6f, hrX * 0.042f)
        makeupPaint.color = Color.argb((strength * 150f).toInt().coerceIn(0, 180), 54, 34, 28)
        canvas.drawPath(path, makeupPaint)
        makeupPaint.maskFilter = null
    }

    private fun drawEyeGlam(
        canvas: Canvas,
        eyePts: List<PointF>,
        isLeft: Boolean,
        strength: Float,
        lumaFactor: Float,
        hrX: Float,
        w: Float,
        h: Float
    ) {
        if (eyePts.size < 6) return
        val pts = eyePts.map { PointF(it.x * w, it.y * h) }
        val minX = pts.minOf { it.x }
        val maxX = pts.maxOf { it.x }
        val eyeW = max(10f, maxX - minX)
        val centerY = pts.map { it.y }.average().toFloat()

        // Upper lid points sorted from inner corner to outer corner
        val upperPts = pts.filter { it.y <= centerY + eyeW * 0.08f }
            .sortedBy { if (isLeft) -it.x else it.x }
        if (upperPts.size < 3) return

        val lidPath = Path().apply {
            moveTo(upperPts.first().x, upperPts.first().y)
            for (i in 1 until upperPts.size) {
                lineTo(upperPts[i].x, upperPts[i].y)
            }
        }

        // 1. Soft rose-bronze eyeshadow wash above upper lid
        makeupPaint.reset()
        makeupPaint.isAntiAlias = true
        makeupPaint.style = Paint.Style.STROKE
        makeupPaint.strokeCap = Paint.Cap.ROUND
        makeupPaint.strokeWidth = max(6f, eyeW * 0.34f)
        makeupPaint.color = Color.argb(
            (strength * 78f * lumaFactor).toInt().coerceIn(0, 105),
            174, 88, 114
        )
        makeupPaint.maskFilter = BlurMaskFilter(max(5f, eyeW * 0.22f), BlurMaskFilter.Blur.NORMAL)
        canvas.save()
        canvas.translate(0f, -eyeW * 0.16f)
        canvas.drawPath(lidPath, makeupPaint)
        canvas.restore()

        // 2. Sleek winged eyeliner extending delicately outward & upward
        val outerPt = upperPts.last()
        val wingSign = if (isLeft) -1f else 1f
        val wingPath = Path(lidPath).apply {
            quadTo(
                outerPt.x + wingSign * eyeW * 0.16f,
                outerPt.y - eyeW * 0.04f,
                outerPt.x + wingSign * eyeW * 0.28f,
                outerPt.y - eyeW * 0.16f
            )
        }
        makeupPaint.maskFilter = BlurMaskFilter(max(1f, hrX * 0.012f), BlurMaskFilter.Blur.NORMAL)
        makeupPaint.strokeWidth = max(2.2f, eyeW * 0.11f)
        makeupPaint.color = Color.argb((strength * 218f).toInt().coerceIn(0, 238), 22, 16, 22)
        canvas.drawPath(wingPath, makeupPaint)

        // 3. Delicate curled upper lashes fanning outward
        makeupPaint.maskFilter = null
        makeupPaint.strokeWidth = max(1.5f, eyeW * 0.048f)
        makeupPaint.color = Color.argb((strength * 195f).toInt().coerceIn(0, 220), 20, 14, 20)
        val lashCount = 5
        for (i in 0 until lashCount) {
            val t = (i + 1).toFloat() / (lashCount + 1).toFloat()
            val idx = ((upperPts.size - 1) * t).toInt().coerceIn(0, upperPts.lastIndex)
            val base = upperPts[idx]
            val lashLen = eyeW * (0.14f + t * 0.14f) * strength
            val lashX = base.x + wingSign * lashLen * (0.35f + t * 0.55f)
            val lashY = base.y - lashLen * (0.88f - t * 0.15f)
            canvas.drawLine(base.x, base.y, lashX, lashY, makeupPaint)
        }
    }

    private fun drawFeminineLips(
        canvas: Canvas,
        anchor: TrackedAnchorState,
        makeup: MakeupConfig,
        vis: Float,
        lumaFactor: Float,
        hrX: Float,
        w: Float,
        h: Float
    ) {
        val uTop = anchor.upperLipTop
        val uBot = anchor.upperLipBottom
        val lTop = anchor.lowerLipTop
        val lBot = anchor.lowerLipBottom
        if (uTop.size < 4 || lBot.size < 4) return

        val lipColor = scaleColorLuminance(makeup.lipColorArgb, lumaFactor)
        val alpha = (makeup.lipIntensity * 172f * vis).toInt().coerceIn(0, 205)

        // Upper lip path (slightly fuller Cupid's bow)
        val upperPath = Path()
        uTop.forEachIndexed { i, pt ->
            val x = pt.x * w
            val y = pt.y * h - hrX * 0.015f
            if (i == 0) upperPath.moveTo(x, y) else upperPath.lineTo(x, y)
        }
        if (uBot.isNotEmpty()) {
            for (i in uBot.indices.reversed()) {
                upperPath.lineTo(uBot[i].x * w, uBot[i].y * h)
            }
        }
        upperPath.close()

        // Lower lip path (plump feminine curve)
        val lowerPath = Path()
        if (lTop.isNotEmpty()) {
            lTop.forEachIndexed { i, pt ->
                val x = pt.x * w
                val y = pt.y * h
                if (i == 0) lowerPath.moveTo(x, y) else lowerPath.lineTo(x, y)
            }
            for (i in lBot.indices.reversed()) {
                lowerPath.lineTo(lBot[i].x * w, lBot[i].y * h + hrX * 0.022f)
            }
        } else {
            lBot.forEachIndexed { i, pt ->
                if (i == 0) lowerPath.moveTo(pt.x * w, pt.y * h) else lowerPath.lineTo(pt.x * w, pt.y * h)
            }
        }
        lowerPath.close()

        makeupPaint.reset()
        makeupPaint.isAntiAlias = true
        makeupPaint.style = Paint.Style.FILL
        makeupPaint.color = lipColor
        makeupPaint.alpha = alpha
        makeupPaint.maskFilter = BlurMaskFilter(max(2f, hrX * 0.024f), BlurMaskFilter.Blur.NORMAL)
        canvas.drawPath(upperPath, makeupPaint)
        canvas.drawPath(lowerPath, makeupPaint)

        // Soft glossy satin highlight on lower lip center
        val centerIdx = lBot.size / 2
        val glossX = lBot[centerIdx].x * w
        val glossY = lBot[centerIdx].y * h - hrX * 0.025f
        makeupPaint.color = Color.argb((makeup.lipIntensity * 95f * vis).toInt().coerceIn(0, 120), 255, 240, 246)
        makeupPaint.maskFilter = BlurMaskFilter(max(2.5f, hrX * 0.03f), BlurMaskFilter.Blur.NORMAL)
        canvas.drawOval(
            glossX - hrX * 0.10f,
            glossY - hrX * 0.028f,
            glossX + hrX * 0.10f,
            glossY + hrX * 0.028f,
            makeupPaint
        )
        makeupPaint.maskFilter = null
    }

    private fun renderFrontHair(
        canvas: Canvas,
        anchor: TrackedAnchorState,
        hair: HairConfig,
        lumaFactor: Float,
        w: Float,
        h: Float
    ) {
        val hcX = anchor.headCenter.x * w
        val hcY = anchor.headCenter.y * h
        val hrX = anchor.headRadiusX * w
        val hrY = anchor.headRadiusY * h
        val swayPx = anchor.hairSwayOffset * w * 1.55f

        val baseColor = scaleColorLuminance(hair.colorArgb, lumaFactor)
        val sheenColor = scaleColorLuminance(hair.highlightArgb, lumaFactor * 1.06f)
        val deepColor = scaleColorLuminance(hair.colorArgb, lumaFactor * 0.56f)

        val vol = 0.88f + hair.volume * 0.48f
        val topCrownY = hcY - hrY * (1.28f + hair.volume * 0.24f)
        val hairlineY = hcY - hrY * 0.64f
        val lockBottomY = hcY + hrY * (1.72f + hair.length * 1.98f)
        val waveAmp = hrX * 0.19f * hair.waveIntensity
        val partX = hcX - hrX * 0.14f // flattering soft off-center part

        val save = canvas.save()
        canvas.rotate(anchor.headRollDeg * 0.82f, hcX, hcY)

        // Left face-framing & shoulder-draping lock
        val leftLock = Path().apply {
            moveTo(partX, topCrownY + hrY * 0.06f)
            // Soft crown sweep left
            cubicTo(
                hcX - hrX * 0.92f * vol, topCrownY - hrY * 0.05f,
                hcX - hrX * 1.38f * vol, hcY - hrY * 0.35f,
                hcX - hrX * 1.34f * vol + swayPx * 0.35f, hcY + hrY * 0.55f
            )
            // Flowing medium-long wave down over left shoulder
            cubicTo(
                hcX - hrX * 1.52f * vol - waveAmp + swayPx * 0.8f, hcY + hrY * 1.35f,
                hcX - hrX * 1.18f * vol + waveAmp + swayPx * 1.1f, lockBottomY - hrY * 0.45f,
                hcX - hrX * 0.94f + swayPx * 1.25f, lockBottomY
            )
            // Tapered wispy tip curving gracefully back up along cheek & jawline (slims male jaw!)
            cubicTo(
                hcX - hrX * 0.68f + swayPx * 0.9f, lockBottomY - hrY * 0.52f,
                hcX - hrX * 0.84f + swayPx * 0.35f, hcY + hrY * 0.72f,
                hcX - hrX * 0.76f, hcY + hrY * 0.08f
            )
            // Cheek-skimming curtain bang curve back up to part
            cubicTo(
                hcX - hrX * 0.76f, hcY - hrY * 0.46f,
                partX - hrX * 0.34f, hairlineY - hrY * 0.12f,
                partX, hairlineY + hrY * 0.06f
            )
            close()
        }

        // Right face-framing & shoulder-draping lock
        val rightLock = Path().apply {
            moveTo(partX, topCrownY + hrY * 0.06f)
            cubicTo(
                hcX + hrX * 0.96f * vol, topCrownY - hrY * 0.06f,
                hcX + hrX * 1.42f * vol, hcY - hrY * 0.34f,
                hcX + hrX * 1.36f * vol + swayPx * 0.35f, hcY + hrY * 0.55f
            )
            cubicTo(
                hcX + hrX * 1.54f * vol + waveAmp + swayPx * 0.8f, hcY + hrY * 1.35f,
                hcX + hrX * 1.20f * vol - waveAmp + swayPx * 1.1f, lockBottomY - hrY * 0.45f,
                hcX + hrX * 0.96f + swayPx * 1.25f, lockBottomY
            )
            cubicTo(
                hcX + hrX * 0.68f + swayPx * 0.9f, lockBottomY - hrY * 0.52f,
                hcX + hrX * 0.84f + swayPx * 0.35f, hcY + hrY * 0.72f,
                hcX + hrX * 0.76f, hcY + hrY * 0.08f
            )
            cubicTo(
                hcX + hrX * 0.78f, hcY - hrY * 0.48f,
                partX + hrX * 0.42f, hairlineY - hrY * 0.14f,
                partX, hairlineY + hrY * 0.06f
            )
            close()
        }

        // Draw dimensional hair locks with rich top-to-bottom specular sheen gradient
        hairPaint.reset()
        hairPaint.isAntiAlias = true
        hairPaint.style = Paint.Style.FILL
        hairPaint.alpha = (242 * anchor.confidence).toInt()
        hairPaint.shader = LinearGradient(
            hcX, topCrownY, hcX + swayPx, lockBottomY,
            intArrayOf(deepColor, baseColor, sheenColor, baseColor, deepColor),
            floatArrayOf(0f, 0.22f, 0.42f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(leftLock, hairPaint)
        canvas.drawPath(rightLock, hairPaint)

        // Silky highlight ribbons catching light along the waves
        hairHighlightPaint.reset()
        hairHighlightPaint.isAntiAlias = true
        hairHighlightPaint.style = Paint.Style.STROKE
        hairHighlightPaint.strokeCap = Paint.Cap.ROUND
        hairHighlightPaint.color = sheenColor
        hairHighlightPaint.alpha = (115 * anchor.confidence).toInt()
        hairHighlightPaint.strokeWidth = max(2.5f, hrX * 0.055f)
        hairHighlightPaint.maskFilter = BlurMaskFilter(max(2f, hrX * 0.025f), BlurMaskFilter.Blur.NORMAL)

        for (sign in listOf(-1f, 1f)) {
            for (k in 0..2) {
                val spread = 0.88f + k * 0.17f
                val ribbon = Path().apply {
                    moveTo(partX + sign * hrX * (0.14f + k * 0.12f), topCrownY + hrY * 0.16f)
                    cubicTo(
                        hcX + sign * hrX * spread * vol, hcY - hrY * 0.18f,
                        hcX + sign * hrX * (spread + 0.16f) * vol + sign * waveAmp * 0.7f + swayPx * 0.7f,
                        hcY + hrY * 0.95f,
                        hcX + sign * hrX * (spread - 0.06f) + swayPx * 1.15f,
                        lockBottomY - hrY * (0.12f + k * 0.18f)
                    )
                }
                canvas.drawPath(ribbon, hairHighlightPaint)
            }
        }
        hairHighlightPaint.maskFilter = null

        canvas.restoreToCount(save)
    }

    private fun isRegionSkin(bitmap: Bitmap, px: Int, py: Int, canvasW: Float, canvasH: Float): Boolean {
        val bx = ((px / max(1f, canvasW)) * bitmap.width).toInt()
        val by = ((py / max(1f, canvasH)) * bitmap.height).toInt()
        if (bx !in 2 until bitmap.width - 2 || by !in 2 until bitmap.height - 2) return false
        val pixel = bitmap.getPixel(bx, by)
        return isSkinChroma(Color.red(pixel), Color.green(pixel), Color.blue(pixel))
    }

    private fun sampleLocalSkinColor(
        bitmap: Bitmap,
        px: Int,
        py: Int,
        fallback: Int,
        canvasW: Float,
        canvasH: Float
    ): Int {
        val bx = ((px / max(1f, canvasW)) * bitmap.width).toInt()
        val by = ((py / max(1f, canvasH)) * bitmap.height).toInt()
        if (bx !in 2 until bitmap.width - 2 || by !in 2 until bitmap.height - 2) return fallback
        val pixel = bitmap.getPixel(bx, by)
        val r = (Color.red(pixel) * 0.55f + Color.red(fallback) * 0.45f).toInt().coerceIn(35, 250)
        val g = (Color.green(pixel) * 0.55f + Color.green(fallback) * 0.45f).toInt().coerceIn(28, 242)
        val b = (Color.blue(pixel) * 0.55f + Color.blue(fallback) * 0.45f).toInt().coerceIn(24, 234)
        return Color.rgb(r, g, b)
    }

    private fun isSkinChroma(r: Int, g: Int, b: Int): Boolean {
        // YCbCr skin-tone gate: works across light-to-deep skin tones while rejecting shirts/backgrounds
        val y = 0.299f * r + 0.587f * g + 0.114f * b
        val cb = 128f - 0.168736f * r - 0.331264f * g + 0.5f * b
        val cr = 128f + 0.5f * r - 0.418688f * g - 0.081312f * b
        return y > 28f && cb in 74f..132f && cr in 130f..178f
    }

    private fun scaleColorLuminance(argb: Int, scale: Float): Int {
        val r = (Color.red(argb) * scale).toInt().coerceIn(0, 255)
        val g = (Color.green(argb) * scale).toInt().coerceIn(0, 255)
        val b = (Color.blue(argb) * scale).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(argb), r, g, b)
    }
}
