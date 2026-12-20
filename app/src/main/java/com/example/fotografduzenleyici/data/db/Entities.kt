package com.example.fotografduzenleyici.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Taranmış her fotoğraf için bir satır (yüzü olmasa bile; tekrar taranmasın diye). */
@Entity(tableName = "photo_scans")
data class PhotoScanEntity(
    @PrimaryKey val photoId: Long,
    val faceCount: Int,
    val scannedAt: Long,
    /** Fotoğraf türü (ekran görüntüsü, belge, manzara...) analizi yapıldı mı? */
    @ColumnInfo(defaultValue = "0") val tagged: Boolean = false,
    /** Analizin sürümü; sürüm yükselince eski fotoğraflar yalnızca yeniden analiz edilir (yüzler korunur). */
    @ColumnInfo(defaultValue = "0") val analysisVersion: Int = 0,
    /** Keskinlik ölçüsü (Laplace varyansı). Kopya seçerken ve bulanıklık tespitinde kullanılır. */
    val sharpness: Float? = null,
    /** 64 bitlik görsel parmak izi (dHash); benzer fotoğrafları bulmak için. */
    val dhash: Long? = null,
    val pixels: Long? = null,
)

/**
 * Uygulamanın taşıdığı her fotoğraf için kayıt: ilk (orijinal) klasörü ve yeni klasörü.
 * "Geri al" bu kayıttan çalışır.
 */
@Entity(tableName = "move_log")
data class MoveLogEntity(
    @PrimaryKey val photoId: Long,
    val originalPath: String,
    val movedPath: String,
    val movedAt: Long,
)

/** Bir fotoğrafın otomatik etiketi (ör. "screenshot", "country:Türkiye"). Albümler bunlardan oluşur. */
@Entity(tableName = "photo_tags", primaryKeys = ["photoId", "tag"], indices = [Index("tag")])
data class PhotoTagEntity(
    val photoId: Long,
    val tag: String,
)

/**
 * Bulunan her yüz. Koordinatlar fotoğrafın DÜZ (EXIF dönüşü uygulanmış) hâline göre
 * 0..1 arasında normalize edilmiştir.
 *
 * [embedding]: MobileFaceNet çıktısı (192 float, L2-normalize, little-endian bayt dizisi).
 * Yüz çok küçükse null kalır ve kişi gruplamaya katılmaz.
 * [personId]: Gruplama sonrası atanan kişi.
 */
@Entity(tableName = "faces", indices = [Index("photoId"), Index("personId")])
data class FaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val photoId: Long,
    val boxLeft: Float,
    val boxTop: Float,
    val boxRight: Float,
    val boxBottom: Float,
    val leftEyeX: Float?,
    val leftEyeY: Float?,
    val rightEyeX: Float?,
    val rightEyeY: Float?,
    val embedding: ByteArray? = null,
    val personId: Long? = null,
)

/**
 * Bir kişi (yüz kümesi). [centroid] kümedeki embedding'lerin TOPLAMIDIR
 * (karşılaştırırken normalize edilir), [faceCount] küme büyüklüğü.
 * [coverFaceId]: kapak olarak gösterilen en büyük yüz.
 */
@Entity(tableName = "persons")
data class PersonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String? = null,
    val centroid: ByteArray,
    val faceCount: Int,
    val coverFaceId: Long,
    val coverArea: Float,
)
