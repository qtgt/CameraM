package com.cameramapp.cameram.watermark

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

data class LocationInfo(
    val latitude: Double,
    val longitude: Double,
    val label: String
)

/**
 * Resolves the current place for the watermark: last known fix first, then a
 * single fresh request, then reverse geocoding with a coordinate fallback.
 * Every failure path returns null so capture never blocks on location.
 */
class LocationProvider(context: Context) {

    private val appContext = context.applicationContext
    private val geocoder: Geocoder? =
        if (Geocoder.isPresent()) Geocoder(appContext, Locale.getDefault()) else null
    private val labelCache = ConcurrentHashMap<String, String>()

    fun hasPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun lastKnownLocation(): Location? {
        if (!hasPermission()) return null
        val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        var best: Location? = null
        for (provider in listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )) {
            val location = try {
                manager.getLastKnownLocation(provider)
            } catch (e: Exception) {
                null
            } ?: continue
            if (best == null || location.time > best.time) best = location
        }
        return best
    }

    suspend fun resolveLocation(timeoutMs: Long = 3500L): LocationInfo? = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext null
        val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext null

        val cachedFix = lastKnownLocation()?.takeIf {
            System.currentTimeMillis() - it.time < 10 * 60 * 1000L
        }
        val location = cachedFix ?: requestSingleLocation(manager, timeoutMs) ?: lastKnownLocation()
            ?: return@withContext null

        LocationInfo(
            latitude = location.latitude,
            longitude = location.longitude,
            label = reverseGeocode(location.latitude, location.longitude)
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingleLocation(manager: LocationManager, timeoutMs: Long): Location? {
        val providers = ArrayList<String>(2)
        for (provider in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)) {
            try {
                if (manager.isProviderEnabled(provider)) providers.add(provider)
            } catch (e: Exception) {
                // provider not available on this device
            }
        }
        if (providers.isEmpty()) return null

        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { continuation ->
                val signal = CancellationSignal()
                val executor = ContextCompat.getMainExecutor(appContext)
                var delivered = false
                continuation.invokeOnCancellation { signal.cancel() }
                for (provider in providers) {
                    try {
                        LocationManagerCompat.getCurrentLocation(
                            manager, provider, signal, executor
                        ) { location ->
                            if (!delivered && continuation.isActive) {
                                delivered = true
                                continuation.resume(location)
                            }
                        }
                    } catch (e: Exception) {
                        // ignore this provider
                    }
                }
            }
        }
    }

    private fun reverseGeocode(latitude: Double, longitude: Double): String {
        val fallback = String.format(Locale.US, "%.4f, %.4f", latitude, longitude)
        val key = String.format(Locale.US, "%.3f,%.3f", latitude, longitude)
        labelCache[key]?.let { return it }

        val geocoder = this.geocoder ?: return fallback
        val label = try {
            @Suppress("DEPRECATION")
            val addresses = geocoder.getFromLocation(latitude, longitude, 1)
            val address = addresses?.firstOrNull()
            if (address == null) fallback else buildLabel(address) ?: fallback
        } catch (e: Exception) {
            fallback
        }
        labelCache[key] = label
        return label
    }

    private fun buildLabel(address: Address): String? {
        val parts = ArrayList<String>(4)
        fun add(value: String?) {
            val text = value?.trim().orEmpty()
            if (text.isEmpty() || parts.size >= 4) return
            if (parts.any { it == text || it.contains(text) || text.contains(it) }) return
            parts.add(text)
        }
        add(address.adminArea)
        add(address.locality)
        add(address.subLocality)
        add(address.thoroughfare)
        add(address.featureName)
        if (parts.isEmpty()) return null
        val separator = if (Locale.getDefault().language == "zh") "" else ", "
        return parts.joinToString(separator)
    }
}
