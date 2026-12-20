package com.example.fotografduzenleyici.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Kopya aramak için gereken satır. */
data class HashRow(
    val photoId: Long,
    val dhash: Long,
    val sharpness: Float?,
    val pixels: Long?,
)

/** "Albümler" ekranındaki bir satır. */
data class AlbumSummary(
    val tag: String,
    val photoCount: Int,
    val coverPhotoId: Long,
)

/** "Kişiler" ekranındaki bir satır. */
data class PersonSummary(
    val personId: Long,
    val name: String?,
    val photoCount: Int,
    val coverPhotoId: Long,
    val boxLeft: Float,
    val boxTop: Float,
    val boxRight: Float,
    val boxBottom: Float,
)

@Dao
abstract class PhotoDao {

    // ---- Tarama ----

    @Query("SELECT * FROM photo_scans")
    abstract fun observeScans(): Flow<List<PhotoScanEntity>>

    @Query("SELECT photoId FROM photo_scans")
    abstract suspend fun scannedIds(): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertScan(scan: PhotoScanEntity)

    @Insert
    protected abstract suspend fun insertFaces(faces: List<FaceEntity>)

    @Query("DELETE FROM faces WHERE photoId = :photoId")
    protected abstract suspend fun deleteFaces(photoId: Long)

    @Query("SELECT * FROM photo_scans")
    abstract suspend fun allScans(): List<PhotoScanEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertTags(tags: List<PhotoTagEntity>)

    @Query("DELETE FROM photo_tags WHERE photoId = :photoId")
    protected abstract suspend fun deleteTags(photoId: Long)

    /**
     * Bir fotoğrafın analiz sonucunu kaydeder. [faces] null ise yüzler dokunulmadan bırakılır
     * (yalnızca etiketler yenilenir; [faceCount] eski değerdir).
     */
    @Transaction
    open suspend fun saveAnalysis(
        photoId: Long,
        faces: List<FaceEntity>?,
        faceCount: Int,
        tags: Set<String>,
        analysisVersion: Int,
        sharpness: Float?,
        dhash: Long?,
        pixels: Long?,
    ) {
        if (faces != null) deleteFaces(photoId)
        insertScan(
            PhotoScanEntity(
                photoId, faceCount, System.currentTimeMillis(), tagged = true,
                analysisVersion = analysisVersion, sharpness = sharpness, dhash = dhash, pixels = pixels,
            )
        )
        if (!faces.isNullOrEmpty()) insertFaces(faces)
        deleteTags(photoId)
        if (tags.isNotEmpty()) insertTags(tags.map { PhotoTagEntity(photoId, it) })
    }

    // ---- Kopyalar ve silinecek adayları ----

    @Query(
        "SELECT photoId, dhash, sharpness, pixels FROM photo_scans WHERE dhash IS NOT NULL " +
            "AND photoId NOT IN (SELECT photoId FROM photo_tags WHERE tag IN ('screenshot', 'reason:dark'))"
    )
    abstract suspend fun hashRows(): List<HashRow>

    @Query("DELETE FROM photo_tags WHERE tag = 'reason:duplicate'")
    protected abstract suspend fun clearDuplicateTags()

    @Query("DELETE FROM photo_tags WHERE tag = 'trash'")
    protected abstract suspend fun clearTrashTags()

    @Query("SELECT DISTINCT photoId FROM photo_tags WHERE tag LIKE 'reason:%'")
    protected abstract suspend fun photoIdsWithReason(): List<Long>

    /** Kopya etiketlerini yeniler ve "trash" etiketini tüm nedenlerin birleşiminden yeniden kurar. */
    @Transaction
    open suspend fun replaceDuplicateTags(ids: List<Long>) {
        clearDuplicateTags()
        if (ids.isNotEmpty()) insertTags(ids.map { PhotoTagEntity(it, "reason:duplicate") })
        clearTrashTags()
        val trash = photoIdsWithReason()
        if (trash.isNotEmpty()) insertTags(trash.map { PhotoTagEntity(it, "trash") })
    }

    @Query("SELECT * FROM photo_tags")
    abstract suspend fun allTags(): List<PhotoTagEntity>

    // ---- Taşıma kaydı (Geri al için) ----

    @Query("SELECT * FROM move_log WHERE photoId = :photoId")
    protected abstract suspend fun getMoveLog(photoId: Long): MoveLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun putMoveLog(entry: MoveLogEntity)

    @Query("SELECT * FROM move_log")
    abstract suspend fun allMoveLogs(): List<MoveLogEntity>

    @Query("DELETE FROM move_log WHERE photoId = :photoId")
    abstract suspend fun deleteMoveLog(photoId: Long)

    @Query("SELECT COUNT(*) FROM move_log")
    abstract fun observeMoveLogCount(): Flow<Int>

    /** Fotoğraf birden çok kez taşınsa bile "orijinal" yol ilk taşımadaki yol olarak kalır. */
    @Transaction
    open suspend fun recordMove(photoId: Long, originalPath: String, movedPath: String) {
        val existing = getMoveLog(photoId)
        putMoveLog(MoveLogEntity(photoId, existing?.originalPath ?: originalPath, movedPath, System.currentTimeMillis()))
    }

    // ---- Albümler ----

    @Query("SELECT tag AS tag, COUNT(*) AS photoCount, MAX(photoId) AS coverPhotoId FROM photo_tags GROUP BY tag")
    abstract fun observeAlbums(): Flow<List<AlbumSummary>>

    @Query("SELECT photoId FROM photo_tags WHERE tag = :tag")
    abstract fun observeAlbumPhotoIds(tag: String): Flow<List<Long>>

    // ---- Kişiler ----

    @Query("SELECT * FROM faces WHERE personId IS NULL AND embedding IS NOT NULL")
    abstract suspend fun unassignedFaces(): List<FaceEntity>

    @Query("SELECT * FROM persons")
    abstract suspend fun allPersons(): List<PersonEntity>

    @Insert
    abstract suspend fun insertPerson(person: PersonEntity): Long

    @Update
    abstract suspend fun updatePerson(person: PersonEntity)

    @Query("UPDATE faces SET personId = :personId WHERE id = :faceId")
    abstract suspend fun assignFace(faceId: Long, personId: Long)

    @Query("UPDATE persons SET name = :name WHERE id = :personId")
    abstract suspend fun renamePerson(personId: Long, name: String?)

    @Query(
        """
        SELECT p.id AS personId,
               p.name AS name,
               (SELECT COUNT(DISTINCT photoId) FROM faces WHERE personId = p.id) AS photoCount,
               f.photoId AS coverPhotoId,
               f.boxLeft AS boxLeft, f.boxTop AS boxTop,
               f.boxRight AS boxRight, f.boxBottom AS boxBottom
        FROM persons p JOIN faces f ON f.id = p.coverFaceId
        ORDER BY photoCount DESC, p.id ASC
        """
    )
    abstract fun observePersons(): Flow<List<PersonSummary>>

    @Query("SELECT DISTINCT photoId FROM faces WHERE personId = :personId")
    abstract fun observePersonPhotoIds(personId: Long): Flow<List<Long>>

    @Query("SELECT * FROM persons WHERE id = :id")
    abstract suspend fun getPerson(id: Long): PersonEntity?

    @Query("UPDATE faces SET personId = :to WHERE personId = :from")
    protected abstract suspend fun reassignFaces(from: Long, to: Long)

    @Query("DELETE FROM persons WHERE id = :id")
    protected abstract suspend fun deletePerson(id: Long)

    /** [fromId] kişisinin tüm yüzlerini [intoId] kişisine taşır ve [fromId]'yi siler. */
    @Transaction
    open suspend fun mergePersons(fromId: Long, intoId: Long) {
        if (fromId == intoId) return
        val from = getPerson(fromId) ?: return
        val into = getPerson(intoId) ?: return
        val a = into.centroid.toFloats()
        val b = from.centroid.toFloats()
        val sum = FloatArray(a.size) { a[it] + b[it] }
        val coverFromOther = from.coverArea > into.coverArea
        updatePerson(
            into.copy(
                name = into.name ?: from.name,
                centroid = sum.toBytes(),
                faceCount = into.faceCount + from.faceCount,
                coverFaceId = if (coverFromOther) from.coverFaceId else into.coverFaceId,
                coverArea = maxOf(from.coverArea, into.coverArea),
            )
        )
        reassignFaces(fromId, intoId)
        deletePerson(fromId)
    }

    // ---- Temizlik ----

    @Query("DELETE FROM faces")
    protected abstract suspend fun clearFaces()

    @Query("DELETE FROM photo_scans")
    protected abstract suspend fun clearScans()

    @Query("DELETE FROM persons")
    protected abstract suspend fun clearPersons()

    @Query("DELETE FROM photo_tags")
    protected abstract suspend fun clearTags()

    @Transaction
    open suspend fun clearAll() {
        clearFaces()
        clearScans()
        clearPersons()
        clearTags()
    }
}
