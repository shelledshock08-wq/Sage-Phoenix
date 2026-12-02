package com.example.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import com.example.model.BodyConfig
import com.example.model.TrackedAnchorState
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Real-time 2D mesh deformation engine calibrated specifically for male-to-female feminization:
 * - Softens angular male jawline & chin
 * - Narrows & slopes broad male shoulders
 * - Sculpts proportional feminine chest/bust fullness
 * - Cinches ribcage & waist into an hourglass taper
 * - Expands feminine hip width & enhances curved lower-body/glute silhouette (front & side profile)
 */
class MtfBodyWarpEngine {

    private val meshCols = 20
    private val meshRows = 28
    private val verts = FloatArray((meshCols + 1) * (meshRows + 1) * 2)
    private val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun drawWarpedFrame(
        canvas: Canvas,
        source: Bitmap,
        anchor: TrackedAnchorState,
        body: BodyConfig
    ) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()

        if (!anchor.hasLock || !body.enabled) {
            canvas.drawBitmap(source, null, android.graphics.RectF(0f, 0f, w, h), drawPaint)
            return
        }

        val scale = anchor.confidence.coerceIn(0f, 1f)
        val hcX = anchor.headCenter.x * w
        val hcY = anchor.headCenter.y * h
        val hrX = anchor.headRadiusX * w
        val hrY = anchor.headRadiusY * h

        val lSh = anchor.leftShoulder?.let { PointF(it.x * w, it.y * h) }
        val rSh = anchor.rightShoulder?.let { PointF(it.x * w, it.y * h) }
        val lHip = anchor.leftHip?.let { PointF(it.x * w, it.y * h) }
        val rHip = anchor.rightHip?.let { PointF(it.x * w, it.y * h) }

        // Ensure left is always smaller X regardless of mirror/turn
        val shLeftX = min(lSh?.x ?: (hcX - hrX * 1.9f), rSh?.x ?: (hcX + hrX * 1.9f))
        val shRightX = max(lSh?.x ?: (hcX - hrX * 1.9f), rSh?.x ?: (hcX + hrX * 1.9f))
        val shCenterX = (shLeftX + shRightX) * 0.5f
        val shY = ((lSh?.y ?: (hcY + hrY * 1.55f)) + (rSh?.y ?: (hcY + hrY * 1.55f))) * 0.5f
        val shSpan = max(hrX * 2.1f, shRightX - shLeftX)

        val hipLeftX = min(lHip?.x ?: (shCenterX - shSpan * 0.36f), rHip?.x ?: (shCenterX + shSpan * 0.36f))
        val hipRightX = max(lHip?.x ?: (shCenterX - shSpan * 0.36f), rHip?.x ?: (shCenterX + shSpan * 0.36f))
        val hipCenterX = (hipLeftX + hipRightX) * 0.5f
        val hipY = ((lHip?.y ?: (shY + shSpan * 1.38f)) + (rHip?.y ?: (shY + shSpan * 1.38f))) * 0.5f
        val torsoH = max(shSpan * 1.05f, hipY - shY)
        val hipHalfSpan = max(shSpan * 0.30f, (hipRightX - hipLeftX) * 0.5f)

        // Anatomical anchor positions in pixel space
        val chestY = shY + torsoH * 0.31f
        val bustOffsetX = shSpan * 0.21f
        val bustRadiusX = shSpan * 0.24f
        val bustRadiusY = torsoH * 0.20f

        val waistY = shY + torsoH * 0.65f
        val waistCenterX = shCenterX * 0.4f + hipCenterX * 0.6f
        val waistHalfW = shSpan * 0.38f
        val waistRx = shSpan * 0.28f
        val waistRy = torsoH * 0.22f

        val hipFlareY = hipY + torsoH * 0.08f
        val lowerCurveY = hipY + torsoH * 0.20f
        val hipRx = max(hipHalfSpan * 0.72f, shSpan * 0.30f)
        val hipRy = torsoH * 0.26f

        val jawY = hcY + hrY * 0.58f
        val jawStrength = body.jawFeminize * 0.16f * scale * (0.4f + 0.6f * anchor.faceVisibility)
        val shoulderStrength = body.shoulderNarrow * 0.17f * scale
        val bustStrength = body.chestContour * 0.26f * scale
        val waistStrength = body.waistHourglass * 0.23f * scale
        val hipWidthStrength = body.hipCurveWidth * 0.27f * scale
        val lowerBodyStrength = body.lowerBodyCurve * 0.25f * scale
        val profileYaw = anchor.torsoYawFactor // non-zero when turned sideways

        var idx = 0
        for (row in 0..meshRows) {
            val fy = row.toFloat() / meshRows.toFloat()
            val y = fy * h
            // Keep screen borders pinned so no black edge triangles ever appear
            val edgePinY = borderPin(fy)

            for (col in 0..meshCols) {
                val fx = col.toFloat() / meshCols.toFloat()
                val x = fx * w
                val edgePin = edgePinY * borderPin(fx)

                var dx = 0f
                var dy = 0f

                if (edgePin > 0.001f) {
                    // 1. Male Jaw & Chin Feminization (inward & subtle lift on lower jaw corners)
                    if (jawStrength > 0.002f && abs(y - jawY) < hrY * 1.15f && abs(x - hcX) < hrX * 1.55f) {
                        val jLx = hcX - hrX * 0.72f
                        val jRx = hcX + hrX * 0.72f
                        val gL = gaussian2D(x - jLx, y - jawY, hrX * 0.46f, hrY * 0.42f)
                        val gR = gaussian2D(x - jRx, y - jawY, hrX * 0.46f, hrY * 0.42f)
                        dx += (gL - gR) * hrX * jawStrength
                        dy -= (gL + gR) * hrY * jawStrength * 0.22f
                    }

                    // 2. Male Shoulder Narrowing & Gentle Feminine Slope
                    if (shoulderStrength > 0.002f && abs(y - shY) < torsoH * 0.48f) {
                        val gShL = gaussian2D(x - shLeftX, y - shY, shSpan * 0.26f, torsoH * 0.22f)
                        val gShR = gaussian2D(x - shRightX, y - shY, shSpan * 0.26f, torsoH * 0.22f)
                        dx += (gShL - gShR) * shSpan * shoulderStrength * 0.55f
                        dy += (gShL + gShR) * torsoH * shoulderStrength * 0.14f
                    }

                    // 3. Feminine Chest / Bust Sculpting (proportional fullness + gentle curve lift)
                    if (bustStrength > 0.002f && abs(y - chestY) < torsoH * 0.50f) {
                        val bLx = shCenterX - bustOffsetX
                        val bRx = shCenterX + bustOffsetX
                        val dLx = x - bLx
                        val dLy = y - chestY
                        val gBL = gaussian2D(dLx, dLy, bustRadiusX, bustRadiusY)
                        val dRx = x - bRx
                        val dRy = y - chestY
                        val gBR = gaussian2D(dRx, dRy, bustRadiusX, bustRadiusY)

                        // Radial outward expansion from each bust center + subtle under-bust curve
                        val distL = hypot(dLx.toDouble(), dLy.toDouble()).toFloat().coerceAtLeast(1f)
                        val distR = hypot(dRx.toDouble(), dRy.toDouble()).toFloat().coerceAtLeast(1f)
                        val radScale = shSpan * 0.15f * bustStrength
                        dx += (dLx / distL) * gBL * radScale + (dRx / distR) * gBR * radScale
                        dy += ((dLy / distL) * gBL + (dRy / distR) * gBR) * radScale * 0.75f +
                            (gBL + gBR) * torsoH * 0.028f * bustStrength

                        // Extra profile curvature when turned sideways
                        if (abs(profileYaw) > 0.22f) {
                            val gProfile = gaussian2D(x - shCenterX, y - chestY, shSpan * 0.34f, bustRadiusY)
                            dx += profileYaw * gProfile * shSpan * 0.11f * bustStrength
                        }
                    }

                    // 4. Hourglass Waist Cinching (pulls mid-torso flanks smoothly inward)
                    if (waistStrength > 0.002f && abs(y - waistY) < torsoH * 0.55f) {
                        val wLx = waistCenterX - waistHalfW
                        val wRx = waistCenterX + waistHalfW
                        val gWL = gaussian2D(x - wLx, y - waistY, waistRx, waistRy)
                        val gWR = gaussian2D(x - wRx, y - waistY, waistRx, waistRy)
                        dx += (gWL - gWR) * shSpan * waistStrength * 0.62f
                    }

                    // 5. Wider Feminine Hips (expands pelvis/hip flanks outward for lush hourglass)
                    if (hipWidthStrength > 0.002f && abs(y - hipFlareY) < torsoH * 0.72f) {
                        val hLx = hipCenterX - hipHalfSpan * 1.05f
                        val hRx = hipCenterX + hipHalfSpan * 1.05f
                        val gHL = gaussian2D(x - hLx, y - hipFlareY, hipRx, hipRy)
                        val gHR = gaussian2D(x - hRx, y - hipFlareY, hipRx, hipRy)
                        // Push left hip further left (-dx) and right hip further right (+dx)
                        dx += (-gHL + gHR) * shSpan * hipWidthStrength * 0.68f
                    }

                    // 6. Curved Lower-Body / Glute Feminine Silhouette (front flare + side/3/4 curve)
                    if (lowerBodyStrength > 0.002f && abs(y - lowerCurveY) < torsoH * 0.78f) {
                        val lbLx = hipCenterX - hipHalfSpan * 1.08f
                        val lbRx = hipCenterX + hipHalfSpan * 1.08f
                        val gLbL = gaussian2D(x - lbLx, y - lowerCurveY, hipRx * 1.12f, hipRy * 1.18f)
                        val gLbR = gaussian2D(x - lbRx, y - lowerCurveY, hipRx * 1.12f, hipRy * 1.18f)
                        // Rounded lower-hip-to-upper-thigh fullness
                        dx += (-gLbL + gLbR) * shSpan * lowerBodyStrength * 0.52f
                        dy += (gLbL + gLbR) * torsoH * lowerBodyStrength * 0.08f

                        // Side / three-quarter turn: curved backward-projecting glute contour
                        if (abs(profileYaw) > 0.18f) {
                            val backSideSign = -profileYaw // glute projects opposite to facing yaw
                            val gluteAnchorX = hipCenterX + backSideSign * hipHalfSpan * 0.65f
                            val gGlute = gaussian2D(
                                x - gluteAnchorX,
                                y - lowerCurveY,
                                shSpan * 0.36f,
                                hipRy * 1.15f
                            )
                            dx += backSideSign * gGlute * shSpan * 0.24f * lowerBodyStrength
                            dy += gGlute * torsoH * 0.05f * lowerBodyStrength
                        }
                    }
                }

                verts[idx++] = (x + dx * edgePin).coerceIn(0f, w)
                verts[idx++] = (y + dy * edgePin).coerceIn(0f, h)
            }
        }

        // Draw source bitmap warped across the destination grid
        val saveCount = canvas.save()
        canvas.drawBitmapMesh(
            source,
            meshCols,
            meshRows,
            verts,
            0,
            null,
            0,
            drawPaint
        )
        canvas.restoreToCount(saveCount)
    }

    private fun gaussian2D(dx: Float, dy: Float, rx: Float, ry: Float): Float {
        val nx = dx / max(1f, rx)
        val ny = dy / max(1f, ry)
        val d2 = nx * nx + ny * ny
        if (d2 > 5.5f) return 0f
        return exp(-d2 * 1.35f)
    }

    private fun borderPin(t: Float): Float {
        // Smoothly pins the outermost 6% of the frame to 0 displacement
        val edge = min(t, 1f - t)
        return (edge / 0.06f).coerceIn(0f, 1f)
    }
}
