package com.devbangs.orbit

/** City-level geohash (5 characters, about 5 km). Exact coordinates never leave the phone. */
internal object Geohash {
    private const val BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz"

    fun encode(lat: Double, lng: Double, precision: Int = 5): String {
        var minLat = -90.0
        var maxLat = 90.0
        var minLng = -180.0
        var maxLng = 180.0
        val out = StringBuilder()
        var bit = 0
        var ch = 0
        var even = true
        while (out.length < precision) {
            if (even) {
                val mid = (minLng + maxLng) / 2
                if (lng >= mid) { ch = ch or (1 shl (4 - bit)); minLng = mid } else maxLng = mid
            } else {
                val mid = (minLat + maxLat) / 2
                if (lat >= mid) { ch = ch or (1 shl (4 - bit)); minLat = mid } else maxLat = mid
            }
            even = !even
            if (bit < 4) bit++ else {
                out.append(BASE32[ch])
                bit = 0
                ch = 0
            }
        }
        return out.toString()
    }
}
