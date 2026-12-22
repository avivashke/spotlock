package com.spotlock.app.data

import java.util.UUID

data class Spot(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val address: String = ""
) {
    val label: String
        get() = formatCoords(lat, lon)

    companion object {
        fun create(name: String, lat: Double, lon: Double, address: String = ""): Spot =
            Spot(UUID.randomUUID().toString(), name, lat, lon, address.trim())

        fun formatCoords(lat: Double, lon: Double): String =
            String.format(java.util.Locale.US, "%.5f, %.5f", lat, lon)
    }
}
