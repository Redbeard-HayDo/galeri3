package com.example.fotografduzenleyici.scan

import androidx.room.withTransaction
import com.example.fotografduzenleyici.data.db.AppDatabase
import com.example.fotografduzenleyici.data.db.FaceEntity
import com.example.fotografduzenleyici.data.db.PersonEntity
import com.example.fotografduzenleyici.data.db.toBytes
import com.example.fotografduzenleyici.data.db.toFloats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * Henüz bir kişiye atanmamış yüzleri kosinüs benzerliğiyle gruplar.
 * Önce en büyük (en net) yüzler işlenir; her yüz en benzer kişiye atanır,
 * benzerlik [THRESHOLD] altındaysa yeni kişi oluşturulur.
 * Önceki taramalarda oluşmuş kişiler korunur, yeni yüzler onlara eklenir.
 */
class FaceClusterer(private val db: AppDatabase) {

    private class Cluster(
        var id: Long,
        var name: String?,
        val sum: FloatArray,
        var count: Int,
        var coverFaceId: Long,
        var coverArea: Float,
        var isNew: Boolean,
        var dirty: Boolean,
    )

    /** Atanan yüz sayısını döndürür. */
    suspend fun run(): Int = withContext(Dispatchers.Default) {
        val dao = db.photoDao()
        val faces = dao.unassignedFaces().sortedByDescending { it.area() }
        if (faces.isEmpty()) return@withContext 0

        db.withTransaction {
            val clusters = dao.allPersons().map {
                Cluster(it.id, it.name, it.centroid.toFloats(), it.faceCount, it.coverFaceId, it.coverArea, false, false)
            }.toMutableList()

            for (face in faces) {
                val emb = face.embedding!!.toFloats()
                var best: Cluster? = null
                var bestSim = -1f
                for (c in clusters) {
                    val sim = cosine(c.sum, emb)
                    if (sim > bestSim) { bestSim = sim; best = c }
                }
                val area = face.area()
                val target = if (best != null && bestSim >= THRESHOLD) {
                    best
                } else {
                    Cluster(0, null, FloatArray(emb.size), 0, face.id, area, isNew = true, dirty = true)
                        .also { clusters += it }
                }
                for (i in emb.indices) target.sum[i] += emb[i]
                target.count++
                target.dirty = true
                if (area > target.coverArea) {
                    target.coverArea = area
                    target.coverFaceId = face.id
                }
                if (target.isNew && target.id == 0L) {
                    target.id = dao.insertPerson(target.toEntity())
                }
                dao.assignFace(face.id, target.id)
            }

            for (c in clusters) if (c.dirty) dao.updatePerson(c.toEntity())
        }
        faces.size
    }

    private fun Cluster.toEntity() = PersonEntity(
        id = id,
        name = name,
        centroid = sum.toBytes(),
        faceCount = count,
        coverFaceId = coverFaceId,
        coverArea = coverArea,
    )

    private fun FaceEntity.area() = (boxRight - boxLeft) * (boxBottom - boxTop)

    /** [sum] normalize edilmemiş toplam; [emb] zaten birim vektör. */
    private fun cosine(sum: FloatArray, emb: FloatArray): Float {
        var dot = 0f
        var norm = 0f
        for (i in sum.indices) {
            dot += sum[i] * emb[i]
            norm += sum[i] * sum[i]
        }
        return if (norm <= 0f) -1f else dot / sqrt(norm)
    }

    companion object {
        /** Aynı kişi sayma eşiği. Çok kişiyi birleştiriyorsa yükselt, bir kişiyi bölüyorsa düşür. */
        const val THRESHOLD = 0.6f
    }
}
