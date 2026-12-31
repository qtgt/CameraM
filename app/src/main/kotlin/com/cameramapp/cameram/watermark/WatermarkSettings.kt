package com.cameramapp.cameram.watermark

enum class WatermarkPosition(val label: String) {
    BOTTOM_LEFT("左下"),
    BOTTOM_RIGHT("右下"),
    TOP_LEFT("左上"),
    TOP_RIGHT("右上")
}

enum class WatermarkColor(val label: String, val argb: Int) {
    WHITE("白色", 0xFFFFFFFF.toInt()),
    BLACK("黑色", 0xFF101010.toInt())
}

data class WatermarkSettings(
    val enabled: Boolean = true,
    val showTime: Boolean = true,
    val showLocation: Boolean = true,
    val showCustomText: Boolean = true,
    val customText: String = "",
    val logoPath: String? = null,
    val position: WatermarkPosition = WatermarkPosition.BOTTOM_LEFT,
    val color: WatermarkColor = WatermarkColor.WHITE
) {
    /** True when at least one watermark element can actually be rendered. */
    val hasContent: Boolean
        get() = showTime ||
                showLocation ||
                (showCustomText && customText.isNotBlank()) ||
                logoPath != null
}
