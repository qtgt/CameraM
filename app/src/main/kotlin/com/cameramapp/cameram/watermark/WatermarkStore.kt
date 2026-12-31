package com.cameramapp.cameram.watermark

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/**
 * Persists [WatermarkSettings] in SharedPreferences and keeps an imported logo
 * inside the app's private storage so it survives restarts and permission loss.
 */
class WatermarkStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val logoDir = File(appContext.filesDir, "watermark").apply { mkdirs() }

    fun load(): WatermarkSettings {
        val logoPath = prefs.getString(KEY_LOGO, null)?.takeIf { File(it).exists() }
        return WatermarkSettings(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            showTime = prefs.getBoolean(KEY_SHOW_TIME, true),
            showLocation = prefs.getBoolean(KEY_SHOW_LOCATION, true),
            showCustomText = prefs.getBoolean(KEY_SHOW_CUSTOM, true),
            customText = prefs.getString(KEY_CUSTOM_TEXT, "") ?: "",
            logoPath = logoPath,
            position = enumOrDefault(prefs.getString(KEY_POSITION, null), WatermarkPosition.BOTTOM_LEFT),
            color = enumOrDefault(prefs.getString(KEY_COLOR, null), WatermarkColor.WHITE)
        )
    }

    fun save(settings: WatermarkSettings) {
        prefs.edit()
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putBoolean(KEY_SHOW_TIME, settings.showTime)
            .putBoolean(KEY_SHOW_LOCATION, settings.showLocation)
            .putBoolean(KEY_SHOW_CUSTOM, settings.showCustomText)
            .putString(KEY_CUSTOM_TEXT, settings.customText)
            .putString(KEY_LOGO, settings.logoPath)
            .putString(KEY_POSITION, settings.position.name)
            .putString(KEY_COLOR, settings.color.name)
            .apply()
    }

    /**
     * Decodes the picked image, scales it down and stores it as PNG in app storage.
     * Returns the absolute path of the stored logo, or null when decoding fails.
     */
    fun importLogo(uri: Uri): String? {
        return try {
            val resolver = appContext.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            val largest = maxOf(bounds.outWidth, bounds.outHeight)
            while (largest / (sample * 2) >= MAX_LOGO_DIM) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null

            val scale = MAX_LOGO_DIM.toFloat() / maxOf(decoded.width, decoded.height)
            val finalBitmap = if (scale < 1f) {
                val w = (decoded.width * scale).toInt().coerceAtLeast(1)
                val h = (decoded.height * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, w, h, true).also { if (it !== decoded) decoded.recycle() }
            } else {
                decoded
            }

            val outFile = File(logoDir, "logo_${System.currentTimeMillis()}.png")
            val ok = FileOutputStream(outFile).use { out ->
                finalBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            finalBitmap.recycle()
            if (!ok) {
                outFile.delete()
                return null
            }

            prefs.getString(KEY_LOGO, null)?.let { old ->
                val oldFile = File(old)
                if (oldFile.exists() && oldFile.absolutePath != outFile.absolutePath) oldFile.delete()
            }
            outFile.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    fun deleteLogo(path: String?) {
        if (path.isNullOrBlank()) return
        val file = File(path)
        if (file.exists() && file.absolutePath.startsWith(logoDir.absolutePath)) file.delete()
    }

    /** Decodes the logo for drawing. Call from a background thread. */
    fun loadLogo(path: String?, maxDim: Int = 512): Bitmap? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.exists()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            val largest = maxOf(bounds.outWidth, bounds.outHeight)
            while (largest / (sample * 2) >= maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(path, opts)
        } catch (e: Exception) {
            null
        }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T {
        if (name == null) return default
        return runCatching { enumValueOf<T>(name) }.getOrDefault(default)
    }

    companion object {
        private const val PREFS_NAME = "watermark_prefs"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_SHOW_TIME = "show_time"
        private const val KEY_SHOW_LOCATION = "show_location"
        private const val KEY_SHOW_CUSTOM = "show_custom"
        private const val KEY_CUSTOM_TEXT = "custom_text"
        private const val KEY_LOGO = "logo_path"
        private const val KEY_POSITION = "position"
        private const val KEY_COLOR = "color"
        private const val MAX_LOGO_DIM = 512
    }
}
