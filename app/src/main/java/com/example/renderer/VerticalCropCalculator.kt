package com.example.renderer

import com.example.domain.models.AspectRatioMode
import com.example.domain.models.CalibrationSettings
import com.example.domain.models.CropRegion
import com.example.domain.models.ScreenPosition

/**
 * Pure math calculator dividing a source video horizontally across N vertically stacked smartphones.
 *
 * In normalized video coordinates (v = 0.0 at TOP, v = 1.0 at BOTTOM):
 *   startV = index / N
 *   endV   = (index + 1) / N
 */
object VerticalCropCalculator {

    fun calculateBaseSlice(screenIndex: Int, screenCount: Int): CropRegion {
        require(screenCount in 2..4) { "Screen count must be 2, 3, or 4 (was $screenCount)" }
        require(screenIndex in 0 until screenCount) {
            "Screen index $screenIndex out of range for $screenCount displays"
        }
        val startV = screenIndex.toFloat() / screenCount.toFloat()
        val endV = (screenIndex + 1).toFloat() / screenCount.toFloat()
        return CropRegion(
            screenIndex = screenIndex,
            screenCount = screenCount,
            startU = 0f,
            endU = 1f,
            startV = startV,
            endV = endV,
            position = ScreenPosition.fromIndex(screenIndex, screenCount)
        )
    }

    /**
     * Computes exact virtual UV bounds (in top-down video space) for a single device,
     * applying aspect ratio mode, zoom, bezel compensation, crop boundary fine offset,
     * and horizontal/vertical alignment.
     *
     * Note: returned startU/endU or startV/endV may extend outside [0, 1] when FIT mode
     * adds black letterbox/pillarbox bars; the OpenGL fragment shader renders black outside [0, 1].
     */
    fun calculateRegion(
        screenIndex: Int,
        screenCount: Int,
        videoAspectRatio: Float,
        singleDisplayAspectRatio: Float,
        calibration: CalibrationSettings
    ): CropRegion {
        val base = calculateBaseSlice(screenIndex, screenCount)
        val safeVideoAr = videoAspectRatio.coerceIn(0.2f, 5.0f)
        val safePhoneAr = singleDisplayAspectRatio.coerceIn(0.2f, 5.0f)

        // Combined virtual stacked display aspect ratio:
        // Total height includes optional bezel gaps between adjacent phones.
        val bezelGapPerBoundary = BezelCalibration.gapFractionOfSinglePhone(calibration.bezelCompensationPercent)
        val totalVirtualHeightUnits = screenCount.toFloat() + (screenCount - 1) * bezelGapPerBoundary
        val combinedAspectRatio = safePhoneAr / totalVirtualHeightUnits

        // Determine visible normalized window [visU, visV] across the full stacked display.
        var spanU = 1f
        var spanV = 1f

        when (calibration.aspectRatioMode) {
            AspectRatioMode.FIT -> {
                if (safeVideoAr > combinedAspectRatio) {
                    // Video is wider than combined stack -> fit width, letterbox top/bottom
                    spanU = 1f
                    spanV = safeVideoAr / combinedAspectRatio
                } else {
                    // Video is taller than combined stack -> fit height, pillarbox left/right
                    spanV = 1f
                    spanU = combinedAspectRatio / safeVideoAr
                }
            }
            AspectRatioMode.FILL -> {
                if (safeVideoAr > combinedAspectRatio) {
                    // Fill height, crop left/right sides evenly
                    spanV = 1f
                    spanU = combinedAspectRatio / safeVideoAr
                } else {
                    // Fill width, crop top/bottom evenly
                    spanU = 1f
                    spanV = safeVideoAr / combinedAspectRatio
                }
            }
            AspectRatioMode.STRETCH -> {
                spanU = 1f
                spanV = 1f
            }
            AspectRatioMode.CUSTOM -> {
                // Start from FILL baseline then apply user zoom/alignment sliders
                if (safeVideoAr > combinedAspectRatio) {
                    spanV = 1f
                    spanU = combinedAspectRatio / safeVideoAr
                } else {
                    spanU = 1f
                    spanV = safeVideoAr / combinedAspectRatio
                }
            }
        }

        // Apply user zoom controls (zoom > 1 zooms in, shrinking UV span)
        val hZoom = calibration.horizontalZoom.coerceIn(0.4f, 3.0f)
        val vZoom = calibration.verticalZoom.coerceIn(0.4f, 3.0f)
        spanU /= hZoom
        spanV /= vZoom

        // Center of full video in UV space is (0.5, 0.5), shifted by user alignment
        val centerU = 0.5f + calibration.horizontalAlignment.coerceIn(-0.45f, 0.45f)
        val centerV = 0.5f + calibration.verticalAlignment.coerceIn(-0.45f, 0.45f)

        val fullMinU = centerU - spanU * 0.5f
        val fullMaxU = centerU + spanU * 0.5f
        val fullMinV = centerV - spanV * 0.5f
        val fullMaxV = centerV + spanV * 0.5f

        // This phone's physical vertical interval on the combined virtual display [0..1]
        val (displayStartFrac, displayEndFrac) = BezelCalibration.screenIntervalOnVirtualCanvas(
            screenIndex = screenIndex,
            screenCount = screenCount,
            bezelPercent = calibration.bezelCompensationPercent
        )

        // Fine crop boundary adjustment (shifts slice seam smoothly)
        val boundaryShift = calibration.cropBoundaryOffset.coerceIn(-0.08f, 0.08f)
        val adjustedStartFrac = displayStartFrac + boundaryShift
        val adjustedEndFrac = displayEndFrac + boundaryShift

        val sliceStartV = fullMinV + (fullMaxV - fullMinV) * adjustedStartFrac
        val sliceEndV = fullMinV + (fullMaxV - fullMinV) * adjustedEndFrac

        return CropRegion(
            screenIndex = screenIndex,
            screenCount = screenCount,
            startU = fullMinU,
            endU = fullMaxU,
            startV = sliceStartV,
            endV = sliceEndV,
            position = base.position
        )
    }
}
