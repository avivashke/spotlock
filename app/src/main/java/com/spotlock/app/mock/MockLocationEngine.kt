package com.spotlock.app.mock

import android.annotation.SuppressLint
import android.content.Context
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.SystemClock
import android.util.Log

/**
 * Injects a fixed coordinate into the system location service as a test provider.
 * The caller must already be the selected mock location app, or every call throws
 * SecurityException.
 */
class MockLocationEngine(context: Context) {

    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val providers = listOf(
        LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER
    )

    private var targetLat = 0.0
    private var targetLon = 0.0
    private var started = false

    fun start(lat: Double, lon: Double) {
        targetLat = lat
        targetLon = lon
        for (provider in providers) {
            try {
                addTestProvider(provider)
            } catch (e: IllegalArgumentException) {
                // Already registered as a test provider from an earlier run.
                Log.d(TAG, "test provider $provider already present")
            }
            lm.setTestProviderEnabled(provider, true)
        }
        started = true
        push()
    }

    private fun addTestProvider(provider: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val props = ProviderProperties.Builder()
                .setHasAltitudeSupport(true)
                .setHasSpeedSupport(true)
                .setHasBearingSupport(true)
                .setPowerUsage(ProviderProperties.POWER_USAGE_LOW)
                .setAccuracy(ProviderProperties.ACCURACY_FINE)
                .build()
            lm.addTestProvider(provider, props)
        } else {
            @Suppress("DEPRECATION")
            lm.addTestProvider(
                provider,
                false, false, false, false, true, true, true,
                Criteria.POWER_LOW, Criteria.ACCURACY_FINE
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun push() {
        if (!started) return
        for (provider in providers) {
            val loc = Location(provider).apply {
                latitude = targetLat
                longitude = targetLon
                accuracy = 3f
                altitude = 0.0
                speed = 0f
                bearing = 0f
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    elapsedRealtimeUncertaintyNanos = 1_000_000.0
                }
            }
            try {
                lm.setTestProviderLocation(provider, loc)
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "push to $provider failed: ${e.message}")
            }
        }
    }

    fun stop() {
        started = false
        for (provider in providers) {
            try {
                lm.setTestProviderEnabled(provider, false)
                lm.removeTestProvider(provider)
            } catch (e: Exception) {
                Log.d(TAG, "remove $provider: ${e.message}")
            }
        }
    }

    companion object {
        private const val TAG = "SpotLock"
    }
}
