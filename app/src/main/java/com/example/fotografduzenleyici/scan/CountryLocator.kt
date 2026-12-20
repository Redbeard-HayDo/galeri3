package com.example.fotografduzenleyici.scan

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.cos
import kotlin.math.hypot

/**
 * GPS koordinatından ülke adını (Türkçe) bulur; tamamen cihaz içinde çalışır.
 * Veri: Natural Earth 1:50m sınırları (assets/countries.bin). Ülkeler küçükten büyüğe
 * sıralıdır; böylece başka bir ülkenin içindeki enklavlar (ör. Lesotho) doğru bulunur.
 * Kıyıdan ~50 km içindeki noktalar (deniz/plaj/tekne) en yakın ülkeye atanır.
 */
class CountryLocator private constructor(private val countries: List<Country>) {

    private class Country(val name: String, val rings: List<FloatArray>, val bboxes: List<FloatArray>)

    fun find(lat: Double, lon: Double): String? {
        val x = lon.toFloat()
        val y = lat.toFloat()
        for (c in countries) {
            for (i in c.rings.indices) {
                val b = c.bboxes[i]
                if (x < b[0] || x > b[2] || y < b[1] || y > b[3]) continue
                if (contains(c.rings[i], x, y)) return c.name
            }
        }
        // Kıyıya yakın nokta: en yakın sınır parçasına bak
        val k = cos(Math.toRadians(lat)).coerceAtLeast(0.1)
        var best: String? = null
        var bestDist = Double.MAX_VALUE
        for (c in countries) {
            for (i in c.rings.indices) {
                val b = c.bboxes[i]
                if (x < b[0] - 2 * NEAR || x > b[2] + 2 * NEAR || y < b[1] - NEAR || y > b[3] + NEAR) continue
                val r = c.rings[i]
                var j = 0
                while (j + 3 < r.size) {
                    val d = segmentDistance(lon, lat, r[j], r[j + 1], r[j + 2], r[j + 3], k)
                    if (d < bestDist) {
                        bestDist = d
                        best = c.name
                    }
                    j += 2
                }
            }
        }
        return if (bestDist <= NEAR) best else null
    }

    private fun contains(r: FloatArray, x: Float, y: Float): Boolean {
        var inside = false
        val n = r.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val xi = r[2 * i]
            val yi = r[2 * i + 1]
            val xj = r[2 * j]
            val yj = r[2 * j + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }

    /** Derece cinsinden yaklaşık mesafe (boylam enlem kosinüsüyle ölçeklenir). */
    private fun segmentDistance(px: Double, py: Double, ax: Float, ay: Float, bx: Float, by: Float, k: Double): Double {
        val pxs = px * k
        val axs = ax * k
        val bxs = bx * k
        val dx = bxs - axs
        val dy = (by - ay).toDouble()
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (((pxs - axs) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
        return hypot(pxs - (axs + t * dx), py - (ay + t * dy))
    }

    companion object {
        private const val MAGIC = 0x434E5452
        private const val NEAR = 0.45

        fun load(stream: InputStream): CountryLocator {
            DataInputStream(BufferedInputStream(stream, 1 shl 16)).use { input ->
                require(input.readInt() == MAGIC) { "countries.bin geçersiz" }
                val count = input.readInt()
                val list = ArrayList<Country>(count)
                repeat(count) {
                    input.readUTF() // ISO kodu (şimdilik kullanılmıyor)
                    val name = input.readUTF()
                    val ringCount = input.readInt()
                    val rings = ArrayList<FloatArray>(ringCount)
                    val boxes = ArrayList<FloatArray>(ringCount)
                    repeat(ringCount) {
                        val pts = input.readInt()
                        val ring = FloatArray(pts * 2)
                        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
                        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
                        for (p in 0 until pts) {
                            val x = input.readFloat()
                            val y = input.readFloat()
                            ring[2 * p] = x
                            ring[2 * p + 1] = y
                            if (x < minX) minX = x
                            if (x > maxX) maxX = x
                            if (y < minY) minY = y
                            if (y > maxY) maxY = y
                        }
                        rings += ring
                        boxes += floatArrayOf(minX, minY, maxX, maxY)
                    }
                    list += Country(name, rings, boxes)
                }
                return CountryLocator(list)
            }
        }
    }
}
