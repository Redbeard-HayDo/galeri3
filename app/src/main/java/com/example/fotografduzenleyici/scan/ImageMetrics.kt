package com.example.fotografduzenleyici.scan

import kotlin.math.sqrt

/** Görüntü kalitesi ölçüleri. Girdi: 0..255 gri seviye piksel dizileri (Android'den bağımsız). */
object ImageMetrics {

    /** 4-komşu Laplace varyansı. Büyük = keskin, küçük = bulanık/düz. */
    fun sharpness(gray: IntArray, w: Int, h: Int): Float {
        if (w < 3 || h < 3) return 0f
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val lap = 4 * gray[i] - gray[i - 1] - gray[i + 1] - gray[i - w] - gray[i + w]
                sum += lap
                sumSq += lap.toDouble() * lap
                n++
            }
        }
        val mean = sum / n
        return (sumSq / n - mean * mean).toFloat()
    }

    fun mean(gray: IntArray): Float {
        if (gray.isEmpty()) return 0f
        var s = 0L
        for (g in gray) s += g
        return s.toFloat() / gray.size
    }

    fun std(gray: IntArray): Float {
        if (gray.isEmpty()) return 0f
        val m = mean(gray)
        var s = 0.0
        for (g in gray) s += (g - m) * (g - m)
        return sqrt(s / gray.size).toFloat()
    }

    /** 9x8 gri görüntüden 64 bitlik fark parmak izi (dHash). */
    fun dHash(gray9x8: IntArray): Long {
        require(gray9x8.size == 72) { "9x8 gri görüntü bekleniyor" }
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                if (gray9x8[y * 9 + x] < gray9x8[y * 9 + x + 1]) hash = hash or (1L shl bit)
                bit++
            }
        }
        return hash
    }

    /**
     * Gri görüntüyü 9x8 bloğa ALAN ORTALAMASIYLA indirger ve dHash üretir. Ortalama alınması
     * sıkıştırma gürültüsünü siler; 2'den küçük farklar "eşit" sayılır (düz bölgeler kararlı kalsın).
     */
    fun dHashFromGray(gray: IntArray, w: Int, h: Int): Long {
        val cells = IntArray(72)
        for (cy in 0 until 8) {
            for (cx in 0 until 9) {
                val x0 = cx * w / 9
                val x1 = maxOf(x0 + 1, (cx + 1) * w / 9)
                val y0 = cy * h / 8
                val y1 = maxOf(y0 + 1, (cy + 1) * h / 8)
                var sum = 0L
                var n = 0
                for (y in y0 until minOf(y1, h)) for (x in x0 until minOf(x1, w)) { sum += gray[y * w + x]; n++ }
                cells[cy * 9 + cx] = if (n == 0) 0 else (sum / n).toInt()
            }
        }
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                if (cells[y * 9 + x + 1] - cells[y * 9 + x] >= 2) hash = hash or (1L shl bit)
                bit++
            }
        }
        return hash
    }

    fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)
}
