package com.example.vision

import android.graphics.PointF
import android.os.SystemClock
import com.example.model.TrackedAnchorState
import com.example.model.TrackingMode
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseLandmark
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Multi-tier hybrid Face + Full-Body Pose tracker engineered so the feminine filter
 * never pops off when the user turns their head away, touches their face, or enters low light.
 */
class PersistentAnchorTracker {

    private var state = TrackedAnchorState()
    private var lastFaceTimestampMs = 0L
    private var lastPoseTimestampMs = 0L
    private var lastUpdateTimestampMs = 0L

    // Spring-damper physics for natural medium-long hair sway
    private var lastHeadX = 0.5f
    private var swayPos = 0f
    private var swayVel = 0f

    // Cached relative contours so occlusion hold keeps makeup anchored cleanly to head
    private var cachedRelFaceOval: List<PointF> = emptyList()
    private var cachedRelLeftEye: List<PointF> = emptyList()
    private var cachedRelRightEye: List<PointF> = emptyList()
    private var cachedRelLeftBrow: List<PointF> = emptyList()
    private var cachedRelRightBrow: List<PointF> = emptyList()
    private var cachedRelUpperLipTop: List<PointF> = emptyList()
    private var cachedRelUpperLipBottom: List<PointF> = emptyList()
    private var cachedRelLowerLipTop: List<PointF> = emptyList()
    private var cachedRelLowerLipBottom: List<PointF> = emptyList()
    private var cachedRelNoseBridge: List<PointF> = emptyList()
    private var cachedRelNoseBottom: List<PointF> = emptyList()
    private var cachedRelLeftCheek: PointF? = null
    private var cachedRelRightCheek: PointF? = null

    @Synchronized
    fun reset() {
        state = TrackedAnchorState()
        lastFaceTimestampMs = 0L
        lastPoseTimestampMs = 0L
        lastUpdateTimestampMs = 0L
        swayPos = 0f
        swayVel = 0f
    }

    @Synchronized
    fun updateAmbientLuma(luma: Float) {
        val smoothed = lerp(state.ambientLuma, luma.coerceIn(0f, 1f), 0.15f)
        state = state.copy(ambientLuma = smoothed)
    }

    @Synchronized
    fun update(
        face: Face?,
        pose: Pose?,
        imageWidth: Int,
        imageHeight: Int,
        mirrorX: Boolean
    ): TrackedAnchorState {
        val now = SystemClock.elapsedRealtime()
        val dtSec = if (lastUpdateTimestampMs == 0L) 0.033f
        else ((now - lastUpdateTimestampMs) / 1000f).coerceIn(0.008f, 0.1f)
        lastUpdateTimestampMs = now

        val invW = 1f / max(1, imageWidth).toFloat()
        val invH = 1f / max(1, imageHeight).toFloat()

        fun norm(x: Float, y: Float): PointF {
            val nx = (x * invW).coerceIn(-0.25f, 1.25f)
            val ny = (y * invH).coerceIn(-0.25f, 1.25f)
            return PointF(if (mirrorX) 1f - nx else nx, ny)
        }

        fun posePoint(type: Int, minLikelihood: Float = 0.42f): PointF? {
            val lm = pose?.getPoseLandmark(type) ?: return null
            if (lm.inFrameLikelihood < minLikelihood) return null
            return norm(lm.position.x, lm.position.y)
        }

        // 1. Extract Pose landmarks (shoulders, ears, nose, wrists, hips, knees)
        val pNose = posePoint(PoseLandmark.NOSE, 0.35f)
        val pLeftEar = posePoint(PoseLandmark.LEFT_EAR, 0.30f)
        val pRightEar = posePoint(PoseLandmark.RIGHT_EAR, 0.30f)
        val pLeftShoulder = posePoint(PoseLandmark.LEFT_SHOULDER, 0.38f)
        val pRightShoulder = posePoint(PoseLandmark.RIGHT_SHOULDER, 0.38f)
        val pLeftElbow = posePoint(PoseLandmark.LEFT_ELBOW, 0.35f)
        val pRightElbow = posePoint(PoseLandmark.RIGHT_ELBOW, 0.35f)
        val pLeftWrist = posePoint(PoseLandmark.LEFT_WRIST, 0.35f)
        val pRightWrist = posePoint(PoseLandmark.RIGHT_WRIST, 0.35f)
        val pLeftHip = posePoint(PoseLandmark.LEFT_HIP, 0.35f)
        val pRightHip = posePoint(PoseLandmark.RIGHT_HIP, 0.35f)
        val pLeftKnee = posePoint(PoseLandmark.LEFT_KNEE, 0.30f)
        val pRightKnee = posePoint(PoseLandmark.RIGHT_KNEE, 0.30f)

        val poseHasUpper = (pLeftShoulder != null && pRightShoulder != null) ||
            (pLeftEar != null && pRightEar != null) || pNose != null
        if (poseHasUpper) {
            lastPoseTimestampMs = now
        }

        // 2. Detect hand-near-face occlusion from pose wrists
        val handNearFace = isHandOccludingHead(
            state.headCenter,
            state.headRadiusX,
            state.headRadiusY,
            pLeftWrist,
            pRightWrist
        )

        val hasFace = face != null
        if (hasFace) {
            lastFaceTimestampMs = now
        }

        // 3. Determine head geometry via Primary (Face) or Seamless Handoff (Pose)
        val smoothAlpha = when {
            handNearFace -> 0.16f // Heavy damping when touching face
            state.ambientLuma < 0.25f -> 0.28f // Extra stabilization in low light
            else -> 0.45f
        }

        var nextHeadCenter = state.headCenter
        var nextRadiusX = state.headRadiusX
        var nextRadiusY = state.headRadiusY
        var nextYaw = state.headYawDeg
        var nextRoll = state.headRollDeg
        var nextPitch = state.headPitchDeg
        var nextFaceVis = state.faceVisibility

        if (face != null) {
            val box = face.boundingBox
            val rawCx = (box.left + box.right) * 0.5f * invW
            val cx = if (mirrorX) 1f - rawCx else rawCx
            val cy = (box.top + box.bottom) * 0.5f * invH
            val rx = (box.width() * 0.52f * invW).coerceIn(0.06f, 0.36f)
            val ry = (box.height() * 0.56f * invH).coerceIn(0.08f, 0.44f)

            nextHeadCenter = lerpPoint(state.headCenter, PointF(cx, cy), smoothAlpha)
            nextRadiusX = lerp(state.headRadiusX, rx, smoothAlpha)
            nextRadiusY = lerp(state.headRadiusY, ry, smoothAlpha)

            val rawYaw = if (mirrorX) -face.headEulerAngleY else face.headEulerAngleY
            val rawRoll = if (mirrorX) -face.headEulerAngleZ else face.headEulerAngleZ
            nextYaw = lerp(state.headYawDeg, rawYaw, smoothAlpha)
            nextRoll = lerp(state.headRollDeg, rawRoll, smoothAlpha)
            nextPitch = lerp(state.headPitchDeg, face.headEulerAngleX, smoothAlpha)

            // Smooth feathering when approaching profile (>48 deg)
            val targetVis = (1f - ((abs(nextYaw) - 42f) / 28f).coerceIn(0f, 1f))
            nextFaceVis = lerp(state.faceVisibility, targetVis, 0.35f)

            // Update contours unless occluded by hand (in occlusion hold, keep clean cached contours)
            if (!handNearFace) {
                fun contour(type: Int): List<PointF> {
                    val pts = face.getContour(type)?.points ?: return emptyList()
                    return pts.map { pt -> norm(pt.x, pt.y) }
                }

                val oval = contour(FaceContour.FACE)
                val lEye = contour(FaceContour.LEFT_EYE)
                val rEye = contour(FaceContour.RIGHT_EYE)
                val lBrow = contour(FaceContour.LEFT_EYEBROW_TOP)
                val rBrow = contour(FaceContour.RIGHT_EYEBROW_TOP)
                val uLipT = contour(FaceContour.UPPER_LIP_TOP)
                val uLipB = contour(FaceContour.UPPER_LIP_BOTTOM)
                val lLipT = contour(FaceContour.LOWER_LIP_TOP)
                val lLipB = contour(FaceContour.LOWER_LIP_BOTTOM)
                val nBridge = contour(FaceContour.NOSE_BRIDGE)
                val nBottom = contour(FaceContour.NOSE_BOTTOM)
                val lCheek = contour(FaceContour.LEFT_CHEEK).firstOrNull()
                val rCheek = contour(FaceContour.RIGHT_CHEEK).firstOrNull()

                if (oval.isNotEmpty()) cachedRelFaceOval = toRelative(oval, nextHeadCenter, nextRadiusX, nextRadiusY)
                if (lEye.isNotEmpty()) cachedRelLeftEye = toRelative(lEye, nextHeadCenter, nextRadiusX, nextRadiusY)
                if (rEye.isNotEmpty()) cachedRelRightEye = toRelative(rEye, nextHeadCenter, nextRadiusX, nextRadiusY)
                if (lBrow.isNotEmpty()) cachedRelLeftBrow = toRelative(lBrow, nextHeadCenter, nextRadiusX, nextRadiusY)
                if (rBrow.isNotEmpty()) cachedRelRightBrow = toRelative(rBrow, nextHeadCenter, nextRadiusX, nextRadiusY)
                if (uLipT.isNotEmpty()) cachedRelUpperLipTop = toRelative(uLipT, nextHeadCenter, nextRadiusX, nextRadiusY)
                if (uLipB.isNotEmpty()) cachedRelUpperLipBottom = toRelative(uLipB, nextHeadCenter, nextRadiusX, nextRadiusY)
                if (lLipT.isNotEmpty()) cachedRelLowerLipTop = toRelative(lLipT, nextHeadCenter, nextRadiusX, nextRadiusY)
                if (lLipB.isNotEmpty()) cachedRelLowerLipBottom = toRelative(lLipB, nextHeadCenter, nextRadiusX, nextRadiusY)
                if (nBridge.isNotEmpty()) cachedRelNoseBridge = toRelative(nBridge, nextHeadCenter, nextRadiusX, nextRadiusY)
                if (nBottom.isNotEmpty()) cachedRelNoseBottom = toRelative(nBottom, nextHeadCenter, nextRadiusX, nextRadiusY)
                if (lCheek != null) cachedRelLeftCheek = toRelativePt(lCheek, nextHeadCenter, nextRadiusX, nextRadiusY)
                if (rCheek != null) cachedRelRightCheek = toRelativePt(rCheek, nextHeadCenter, nextRadiusX, nextRadiusY)
            }
        } else if (poseHasUpper) {
            // Seamless handoff to Pose landmarks when user turns head away or covers face completely!
            val estCenter: PointF? = when {
                pLeftEar != null && pRightEar != null -> PointF(
                    (pLeftEar.x + pRightEar.x) * 0.5f,
                    (pLeftEar.y + pRightEar.y) * 0.5f - state.headRadiusY * 0.06f
                )
                pNose != null -> PointF(pNose.x, pNose.y - state.headRadiusY * 0.05f)
                pLeftShoulder != null && pRightShoulder != null -> {
                    val shoulderSpan = hypot(
                        (pRightShoulder.x - pLeftShoulder.x).toDouble(),
                        (pRightShoulder.y - pLeftShoulder.y).toDouble()
                    ).toFloat()
                    PointF(
                        (pLeftShoulder.x + pRightShoulder.x) * 0.5f,
                        (pLeftShoulder.y + pRightShoulder.y) * 0.5f - max(0.14f, shoulderSpan * 0.58f)
                    )
                }
                else -> null
            }

            if (estCenter != null) {
                nextHeadCenter = lerpPoint(state.headCenter, estCenter, 0.34f)
            }

            if (pLeftEar != null && pRightEar != null) {
                val earSpan = hypot(
                    (pRightEar.x - pLeftEar.x).toDouble(),
                    (pRightEar.y - pLeftEar.y).toDouble()
                ).toFloat()
                if (earSpan > 0.06f) {
                    nextRadiusX = lerp(state.headRadiusX, (earSpan * 0.62f).coerceIn(0.08f, 0.32f), 0.2f)
                    nextRadiusY = lerp(state.headRadiusY, (nextRadiusX * 1.24f).coerceIn(0.10f, 0.40f), 0.2f)
                }
                val rollRad = atan2((pRightEar.y - pLeftEar.y).toDouble(), (pRightEar.x - pLeftEar.x).toDouble())
                val rollDeg = Math.toDegrees(rollRad).toFloat().coerceIn(-45f, 45f)
                nextRoll = lerp(state.headRollDeg, rollDeg, 0.25f)

                if (pNose != null && earSpan > 0.05f) {
                    val midX = (pLeftEar.x + pRightEar.x) * 0.5f
                    val yawEst = ((pNose.x - midX) / (earSpan * 0.5f)).coerceIn(-1.2f, 1.2f) * 75f
                    nextYaw = lerp(state.headYawDeg, yawEst, 0.25f)
                } else {
                    // Turned completely around (back of head visible)
                    nextYaw = lerp(state.headYawDeg, if (state.headYawDeg >= 0f) 110f else -110f, 0.15f)
                }
            }

            // If occluded by hand while roughly facing front, keep makeup gently held; if turned away, fade makeup cleanly
            val targetVis = if (handNearFace && abs(nextYaw) < 48f) 0.82f else 0f
            nextFaceVis = lerp(state.faceVisibility, targetVis, 0.18f)
        } else {
            // Neither face nor pose detected on this frame -> gentle inertial fade
            nextFaceVis = lerp(state.faceVisibility, 0f, 0.06f)
        }

        // 4. Smooth full-body pose anchors (shoulders, elbows, wrists, hips, knees)
        val sLeftShoulder = smoothOptPoint(state.leftShoulder, pLeftShoulder, 0.42f)
        val sRightShoulder = smoothOptPoint(state.rightShoulder, pRightShoulder, 0.42f)
        val sLeftElbow = smoothOptPoint(state.leftElbow, pLeftElbow, 0.42f)
        val sRightElbow = smoothOptPoint(state.rightElbow, pRightElbow, 0.42f)
        val sLeftWrist = smoothOptPoint(state.leftWrist, pLeftWrist, 0.45f)
        val sRightWrist = smoothOptPoint(state.rightWrist, pRightWrist, 0.45f)
        val sLeftHip = smoothOptPoint(state.leftHip, pLeftHip, 0.38f)
        val sRightHip = smoothOptPoint(state.rightHip, pRightHip, 0.38f)
        val sLeftKnee = smoothOptPoint(state.leftKnee, pLeftKnee, 0.35f)
        val sRightKnee = smoothOptPoint(state.rightKnee, pRightKnee, 0.35f)

        // Infer synthetic upper-body / hip anchors when close-up so chest & torso never pop off
        val effLeftShoulder: PointF
        val effRightShoulder: PointF
        if (sLeftShoulder != null && sRightShoulder != null) {
            effLeftShoulder = sLeftShoulder
            effRightShoulder = sRightShoulder
        } else {
            val shY = nextHeadCenter.y + nextRadiusY * 1.52f
            val shHalf = nextRadiusX * 1.95f
            effLeftShoulder = PointF(nextHeadCenter.x - shHalf, shY)
            effRightShoulder = PointF(nextHeadCenter.x + shHalf, shY)
        }

        val shoulderMidX = (effLeftShoulder.x + effRightShoulder.x) * 0.5f
        val shoulderMidY = (effLeftShoulder.y + effRightShoulder.y) * 0.5f
        val shoulderSpan = max(
            nextRadiusX * 2.1f,
            hypot(
                (effRightShoulder.x - effLeftShoulder.x).toDouble(),
                (effRightShoulder.y - effLeftShoulder.y).toDouble()
            ).toFloat()
        )

        val hasRealHips = sLeftHip != null && sRightHip != null
        val effLeftHip = sLeftHip ?: PointF(
            shoulderMidX - shoulderSpan * 0.36f,
            shoulderMidY + shoulderSpan * 1.38f
        )
        val effRightHip = sRightHip ?: PointF(
            shoulderMidX + shoulderSpan * 0.36f,
            shoulderMidY + shoulderSpan * 1.38f
        )

        // Estimate torso side-profile yaw factor for side/three-quarter glute & bust curving
        val rawShoulderRatio = abs(effRightShoulder.x - effLeftShoulder.x) / max(0.08f, nextRadiusX * 2.8f)
        val profileFactor = (1f - rawShoulderRatio.coerceIn(0f, 1f)) * (if (nextYaw >= 0f) 1f else -1f)
        val smoothedTorsoYaw = lerp(state.torsoYawFactor, profileFactor, 0.2f)

        // 5. Integrate hair spring-damper physics from horizontal head motion & roll
        val headVx = ((nextHeadCenter.x - lastHeadX) / dtSec).coerceIn(-2.5f, 2.5f)
        lastHeadX = nextHeadCenter.x
        val targetSway = (-headVx * 0.045f + (nextRoll / 45f) * 0.032f).coerceIn(-0.08f, 0.08f)
        val springK = 36f
        val damping = 7.5f
        val accel = (targetSway - swayPos) * springK - swayVel * damping
        swayVel += accel * dtSec
        swayPos = (swayPos + swayVel * dtSec).coerceIn(-0.09f, 0.09f)

        // 6. Determine lock mode & persistence window (2.2 seconds inertial hold)
        val msSinceFace = now - lastFaceTimestampMs
        val msSincePose = now - lastPoseTimestampMs
        val msSinceAny = min(msSinceFace, msSincePose)
        val holdWindowMs = 2200L

        val hasLock = (lastFaceTimestampMs > 0L || lastPoseTimestampMs > 0L) && msSinceAny < holdWindowMs
        val confidence = when {
            hasFace || poseHasUpper -> 1f
            hasLock -> (1f - msSinceAny.toFloat() / holdWindowMs.toFloat()).coerceIn(0.25f, 1f)
            else -> 0f
        }

        val mode = when {
            !hasLock -> TrackingMode.SEARCHING
            handNearFace -> TrackingMode.OCCLUSION_HOLD
            !hasFace && poseHasUpper -> TrackingMode.POSE_HOLD
            !hasFace && !poseHasUpper -> TrackingMode.INERTIAL_HOLD
            state.ambientLuma < 0.26f -> TrackingMode.LOW_LIGHT_LOCK
            else -> TrackingMode.FACE_AND_BODY
        }

        // Reconstruct absolute smoothed contours from cached relative contours
        val absOval = fromRelative(cachedRelFaceOval, nextHeadCenter, nextRadiusX, nextRadiusY)
        val absLEye = fromRelative(cachedRelLeftEye, nextHeadCenter, nextRadiusX, nextRadiusY)
        val absREye = fromRelative(cachedRelRightEye, nextHeadCenter, nextRadiusX, nextRadiusY)
        val absLBrow = fromRelative(cachedRelLeftBrow, nextHeadCenter, nextRadiusX, nextRadiusY)
        val absRBrow = fromRelative(cachedRelRightBrow, nextHeadCenter, nextRadiusX, nextRadiusY)
        val absULipT = fromRelative(cachedRelUpperLipTop, nextHeadCenter, nextRadiusX, nextRadiusY)
        val absULipB = fromRelative(cachedRelUpperLipBottom, nextHeadCenter, nextRadiusX, nextRadiusY)
        val absLLipT = fromRelative(cachedRelLowerLipTop, nextHeadCenter, nextRadiusX, nextRadiusY)
        val absLLipB = fromRelative(cachedRelLowerLipBottom, nextHeadCenter, nextRadiusX, nextRadiusY)
        val absNBridge = fromRelative(cachedRelNoseBridge, nextHeadCenter, nextRadiusX, nextRadiusY)
        val absNBottom = fromRelative(cachedRelNoseBottom, nextHeadCenter, nextRadiusX, nextRadiusY)
        val absLCheek = cachedRelLeftCheek?.let { fromRelativePt(it, nextHeadCenter, nextRadiusX, nextRadiusY) }
        val absRCheek = cachedRelRightCheek?.let { fromRelativePt(it, nextHeadCenter, nextRadiusX, nextRadiusY) }

        state = state.copy(
            hasLock = hasLock,
            mode = mode,
            confidence = confidence,
            faceVisibility = nextFaceVis,
            isOccludedByHand = handNearFace,
            headCenter = nextHeadCenter,
            headRadiusX = nextRadiusX,
            headRadiusY = nextRadiusY,
            headYawDeg = nextYaw,
            headRollDeg = nextRoll,
            headPitchDeg = nextPitch,
            hairSwayOffset = swayPos,
            faceOval = absOval,
            leftEye = absLEye,
            rightEye = absREye,
            leftBrow = absLBrow,
            rightBrow = absRBrow,
            upperLipTop = absULipT,
            upperLipBottom = absULipB,
            lowerLipTop = absLLipT,
            lowerLipBottom = absLLipB,
            noseBridge = absNBridge,
            noseBottom = absNBottom,
            leftCheek = absLCheek,
            rightCheek = absRCheek,
            hasBodyPose = poseHasUpper || hasLock,
            hasLowerBodyPose = hasRealHips,
            leftShoulder = effLeftShoulder,
            rightShoulder = effRightShoulder,
            leftElbow = sLeftElbow,
            rightElbow = sRightElbow,
            leftWrist = sLeftWrist,
            rightWrist = sRightWrist,
            leftHip = effLeftHip,
            rightHip = effRightHip,
            leftKnee = sLeftKnee,
            rightKnee = sRightKnee,
            torsoYawFactor = smoothedTorsoYaw
        )

        return state
    }

    private fun isHandOccludingHead(
        center: PointF,
        rx: Float,
        ry: Float,
        leftWrist: PointF?,
        rightWrist: PointF?
    ): Boolean {
        val thresholdX = rx * 1.65f
        val thresholdY = ry * 1.55f
        fun near(pt: PointF?): Boolean {
            if (pt == null) return false
            return abs(pt.x - center.x) < thresholdX && abs(pt.y - center.y) < thresholdY
        }
        return near(leftWrist) || near(rightWrist)
    }

    private fun toRelative(
        pts: List<PointF>,
        center: PointF,
        rx: Float,
        ry: Float
    ): List<PointF> {
        val safeRx = max(0.02f, rx)
        val safeRy = max(0.02f, ry)
        return pts.map { PointF((it.x - center.x) / safeRx, (it.y - center.y) / safeRy) }
    }

    private fun toRelativePt(pt: PointF, center: PointF, rx: Float, ry: Float): PointF {
        return PointF((pt.x - center.x) / max(0.02f, rx), (pt.y - center.y) / max(0.02f, ry))
    }

    private fun fromRelative(
        rel: List<PointF>,
        center: PointF,
        rx: Float,
        ry: Float
    ): List<PointF> {
        return rel.map { PointF(center.x + it.x * rx, center.y + it.y * ry) }
    }

    private fun fromRelativePt(pt: PointF, center: PointF, rx: Float, ry: Float): PointF {
        return PointF(center.x + pt.x * rx, center.y + pt.y * ry)
    }

    private fun smoothOptPoint(prev: PointF?, next: PointF?, alpha: Float): PointF? {
        if (next == null) return prev
        if (prev == null) return next
        return lerpPoint(prev, next, alpha)
    }

    private fun lerpPoint(a: PointF, b: PointF, t: Float): PointF {
        return PointF(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
