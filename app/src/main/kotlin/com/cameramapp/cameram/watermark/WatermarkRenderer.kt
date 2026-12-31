package com.cameramapp.cameram.watermark

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Draws the capture watermark (timestamp, location, custom text and optional
 * logo) directly onto the full-resolution photo, and can also render a
 * transparent layer of the same size for the live viewfinder preview.
 *
 * All metrics are derived from the image width so the result looks identical
 * on a 12MP JPEG, a 4K frame or the on-screen preview.
 */
object WatermarkRenderer {

    private const val TIME_PATTERN = "yyyy.MM.dd  HH:mm"

    fun formatTime(timeMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat(TIME_PATTERN, Locale.CHINA).format(Date(timeMs))

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        settings: WatermarkSettings,
        timeText: String,
        locationText: String?,
        logo: Bitmap?
    ) {
        if (!settings.enabled || width <= 0 || height <= 0) return

        val entries = ArrayList<Pair<String, Float>>(3)
        if (settings.showTime && timeText.isNotBlank()) entries.add(timeText to 1.22f)
        if (settings.showLocation && !locationText.isNullOrBlank()) entries.add(locationText.trim() to 0.92f)
        if (settings.showCustomText && settings.customText.isNotBlank()) {
            entries.add(settings.customText.trim() to 0.98f)
        }

        val unit = width * 0.026f
        val margin = width * 0.04f
        val gap = unit * 0.6f
        val lineGap = unit * 0.42f
        val color = settings.color.argb
        val shadowColor = if (settings.color == WatermarkColor.WHITE) {
            0x99000000.toInt()
        } else {
            0x99FFFFFF.toInt()
        }

        val paints = entries.map { (_, factor) ->
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                textSize = unit * factor
                typeface = if (factor > 1.1f) {
                    Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                } else {
                    Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                }
                setShadowLayer(unit * 0.22f, 0f, unit * 0.10f, shadowColor)
            }
        }

        val fm = Paint.FontMetrics()
        var textWidth = 0f
        var textHeight = 0f
        val lineHeights = FloatArray(entries.size)
        for (i in entries.indices) {
            val paint = paints[i]
            textWidth = maxOf(textWidth, paint.measureText(entries[i].first))
            paint.getFontMetrics(fm)
            lineHeights[i] = fm.descent - fm.ascent
            textHeight += lineHeights[i]
            if (i > 0) textHeight += lineGap
        }
        val hasText = entries.isNotEmpty()
        val barWidth = maxOf(width * 0.0035f, 2f)

        var logoWidth = 0f
        var logoHeight = 0f
        if (logo != null && logo.width > 0 && logo.height > 0) {
            val targetHeight = maxOf(textHeight, width * 0.10f)
            val scale = targetHeight / logo.height
            logoWidth = logo.width * scale
            logoHeight = targetHeight
            val maxLogoWidth = width * 0.30f
            if (logoWidth > maxLogoWidth) {
                val shrink = maxLogoWidth / logoWidth
                logoWidth = maxLogoWidth
                logoHeight *= shrink
            }
        }
        val hasLogo = logoWidth > 0f

        var blockWidth = 0f
        if (hasLogo) blockWidth += logoWidth
        if (hasLogo && hasText) blockWidth += gap
        if (hasText) blockWidth += barWidth + gap + textWidth
        if (blockWidth <= 0f) return
        val blockHeight = maxOf(textHeight, logoHeight)

        val x0 = when (settings.position) {
            WatermarkPosition.TOP_LEFT, WatermarkPosition.BOTTOM_LEFT -> margin
            WatermarkPosition.TOP_RIGHT, WatermarkPosition.BOTTOM_RIGHT -> width - margin - blockWidth
        }
        val y0 = when (settings.position) {
            WatermarkPosition.TOP_LEFT, WatermarkPosition.TOP_RIGHT -> margin
            WatermarkPosition.BOTTOM_LEFT, WatermarkPosition.BOTTOM_RIGHT -> height - margin - blockHeight
        }

        var cursorX = x0
        if (hasLogo) {
            val top = y0 + (blockHeight - logoHeight) / 2f
            val dest = RectF(cursorX, top, cursorX + logoWidth, top + logoHeight)
            val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
            canvas.drawBitmap(logo!!, null, dest, bitmapPaint)
            cursorX += logoWidth + gap
        }

        if (hasText) {
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                setShadowLayer(unit * 0.18f, 0f, unit * 0.08f, shadowColor)
            }
            canvas.drawRoundRect(
                RectF(cursorX, y0, cursorX + barWidth, y0 + blockHeight),
                barWidth / 2f,
                barWidth / 2f,
                barPaint
            )
            cursorX += barWidth + gap

            var baseline = y0 + (blockHeight - textHeight) / 2f
            for (i in entries.indices) {
                val paint = paints[i]
                paint.getFontMetrics(fm)
                baseline += -fm.ascent
                canvas.drawText(entries[i].first, cursorX, baseline, paint)
                baseline += fm.descent + lineGap
            }
        }
    }

    /**
     * Draws the watermark onto [bitmap]. Returns a mutable bitmap; the input may
     * be recycled when a mutable copy was required.
     */
    fun applyToBitmap(
        bitmap: Bitmap,
        settings: WatermarkSettings,
        timeText: String,
        locationText: String?,
        logo: Bitmap?
    ): Bitmap {
        val target = if (bitmap.isMutable) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, true)
        if (target !== bitmap) bitmap.recycle()
        draw(Canvas(target), target.width, target.height, settings, timeText, locationText, logo)
        return target
    }

    /** Transparent layer with the watermark, used for the live preview. */
    fun renderLayer(
        width: Int,
        height: Int,
        settings: WatermarkSettings,
        timeText: String,
        locationText: String?,
        logo: Bitmap?
    ): Bitmap? {
        if (width <= 0 || height <= 0) return null
        return try {
            val layer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            draw(Canvas(layer), width, height, settings, timeText, locationText, logo)
            layer
        } catch (e: OutOfMemoryError) {
            null
        }
    }
}
