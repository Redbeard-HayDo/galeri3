package com.example.fotografduzenleyici.scan

class DupItem(val id: Long, val hash: Long, val sharpness: Float, val pixels: Long)

/**
 * Birbirine çok benzeyen fotoğrafları (kopya, ardışık çekim) gruplar ve her gruptan
 * EN İYİSİNİ (keskin, sonra yüksek çözünürlüklü) tutup geri kalanları döndürür.
 * Hızlı olması için "güvercin yuvası" yöntemi kullanılır: Hamming mesafesi <= d olan iki
 * hash'in (d+1) parçadan en az biri birebir aynıdır; yalnızca aynı parçayı paylaşanlar karşılaştırılır.
 */
object DuplicateFinder {

    fun findRedundant(items: List<DupItem>, maxDistance: Int = 3): Set<Long> {
        require(maxDistance in 0..8)
        if (items.size < 2) return emptySet()
        val parent = IntArray(items.size) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var c = x
            while (parent[c] != r) { val n = parent[c]; parent[c] = r; c = n }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a); val rb = find(b)
            if (ra != rb) parent[ra] = rb
        }

        val parts = maxDistance + 1
        for (p in 0 until parts) {
            val from = p * 64 / parts
            val to = (p + 1) * 64 / parts
            val width = to - from
            val mask = (1L shl width) - 1
            val buckets = HashMap<Long, MutableList<Int>>()
            for (i in items.indices) {
                val chunk = (items[i].hash ushr from) and mask
                buckets.getOrPut(chunk) { ArrayList() }.add(i)
            }
            for (list in buckets.values) {
                if (list.size < 2 || list.size > MAX_BUCKET) continue
                for (a in 0 until list.size) {
                    for (b in a + 1 until list.size) {
                        if (ImageMetrics.hamming(items[list[a]].hash, items[list[b]].hash) <= maxDistance) {
                            union(list[a], list[b])
                        }
                    }
                }
            }
        }

        val groups = HashMap<Int, MutableList<DupItem>>()
        for (i in items.indices) groups.getOrPut(find(i)) { ArrayList() }.add(items[i])

        val redundant = HashSet<Long>()
        for (g in groups.values) {
            if (g.size < 2) continue
            val keeper = g.maxWithOrNull(
                compareBy<DupItem> { it.sharpness }.thenBy { it.pixels }.thenByDescending { it.id }
            )!!
            for (x in g) if (x.id != keeper.id) redundant += x.id
        }
        return redundant
    }

    private const val MAX_BUCKET = 5000
}
