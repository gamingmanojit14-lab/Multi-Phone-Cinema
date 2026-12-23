package com.example.renderer

/**
 * Converts physical bezel gap percentage into virtual display coordinates so continuous
 * diagonal motion across stacked phones stays aligned across hardware frame gaps.
 */
object BezelCalibration {
    private const val MAX_BEZEL_PERCENT = 20f

    fun gapFractionOfSinglePhone(bezelCompensationPercent: Float): Float {
        return bezelCompensationPercent.coerceIn(0f, MAX_BEZEL_PERCENT) / 100f
    }

    /**
     * Returns [startFrac, endFrac] in [0f, 1f] representing the exact portion of the
     * combined virtual screen occupied by the phone at [screenIndex] (0 = TOP).
     */
    fun screenIntervalOnVirtualCanvas(
        screenIndex: Int,
        screenCount: Int,
        bezelPercent: Float
    ): Pair<Float, Float> {
        require(screenCount in 2..4)
        require(screenIndex in 0 until screenCount)

        val gap = gapFractionOfSinglePhone(bezelPercent)
        val totalUnits = screenCount.toFloat() + (screenCount - 1) * gap
        val startUnits = screenIndex * (1f + gap)
        val endUnits = startUnits + 1f
        return (startUnits / totalUnits) to (endUnits / totalUnits)
    }
}
