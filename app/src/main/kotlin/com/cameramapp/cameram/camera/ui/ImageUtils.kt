package com.cameramapp.cameram.camera.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Size

/** Loads a small thumbnail for the gallery button in the shutter row. */
fun loadThumbnail(context: Context, uri: Uri?, sizePx: Int): Bitmap? {
    if (uri == null) return null
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.contentResolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
        } else {
            val options = BitmapFactory.Options().apply { inSampleSize = 4 }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }
        }
    } catch (e: Exception) {
        null
    }
}

/** Opens the last capture in whatever gallery app is installed. */
fun openInGallery(context: Context, uri: Uri): Boolean {
    val mime = try {
        context.contentResolver.getType(uri)
    } catch (e: Exception) {
        null
    } ?: if (uri.toString().endsWith(".mp4", ignoreCase = true)) "video/*" else "image/*"
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return try {
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        false
    }
}
