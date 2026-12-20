package com.example.fotografduzenleyici.scan

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.example.fotografduzenleyici.data.PhotoItem
import com.example.fotografduzenleyici.data.db.FaceEntity
import com.example.fotografduzenleyici.data.db.toBytes
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

/**
 * Analiz sonucu. [faces] null ise yüzler bu seferlik hesaplanmadı (daha önce taranmıştı);
 * [faceCount] her durumda geçerli yüz sayısıdır.
 */
/** Analiz algoritması değişince artırılır; eski fotoğraflar yeniden analiz edilir (yüzler korunur). */
const val ANALYSIS_VERSION = 2

class Analysis(
    val faces: List<FaceEntity>?,
    val faceCount: Int,
    val tags: Set<String>,
    val sharpness: Float? = null,
    val dhash: Long? = null,
    val pixels: Long? = null,
)

/**
 * Bir fotoğrafı tek seferde çözüp (1) yüzleri bulur/embedding üretir, (2) türünü belirler:
 * ekran görüntüsü, belge, mim, manzara, simge yapı, ülke. Fotoğraf cihazdan çıkmaz.
 */
class PhotoAnalyzer(private val context: Context) {

    private val faceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setMinFaceSize(0.05f)
            .build()
    )
    private val embedder = FaceEmbedder(context)
    private val labeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder().setConfidenceThreshold(0.5f).build()
    )
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val locator: CountryLocator by lazy {
        context.assets.open("countries.bin").use { CountryLocator.load(it) }
    }

    suspend fun analyze(photo: PhotoItem, wantFaces: Boolean, knownFaceCount: Int): Analysis {
        val meta = withContext(Dispatchers.IO) { readMeta(photo) }
        val country = withContext(Dispatchers.Default) {
            if (meta.lat != null && meta.lon != null) locator.find(meta.lat, meta.lon) else null
        }
        val path = "${photo.relativePath}/${photo.displayName}".lowercase()
        var signals = PhotoSignals(
            screenshotPath = SCREENSHOT_HINTS.any { it in path },
            received = MESSAGING_HINTS.any { it in path } || WA_NAME.containsMatchIn(path),
            hasCameraExif = meta.hasCamera,
            labels = emptyMap(),
            textChars = 0,
            faceCount = knownFaceCount,
            country = country,
        )

        val bitmap = withContext(Dispatchers.IO) { decodeUpright(photo.uri) }
        if (bitmap == null) {
            return Analysis(
                faces = if (wantFaces) emptyList() else null,
                faceCount = if (wantFaces) 0 else knownFaceCount,
                tags = PhotoClassifier.classify(signals),
            )
        }
        try {
            // Ekran görüntülerindeki profil fotoğrafları "Kişiler"i kirletmesin
            val faces = when {
                !wantFaces -> null
                signals.screenshotPath -> emptyList()
                else -> detectFaces(photo, bitmap)
            }
            val faceCount = faces?.size ?: knownFaceCount
            val image = InputImage.fromBitmap(bitmap, 0)
            val labels = labeler.process(image).awaitResult().associate { it.text to it.confidence }
            val metrics = withContext(Dispatchers.Default) { computeMetrics(bitmap) }
            signals = signals.copy(
                faceCount = faceCount, labels = labels,
                sharpness = metrics.sharpness, lumaMean = metrics.mean, lumaStd = metrics.std,
            )
            if (PhotoClassifier.needsOcr(signals)) {
                val text = recognizer.process(image).awaitResult().text
                signals = signals.copy(textChars = text.count { !it.isWhitespace() })
            }
            return Analysis(
                faces, faceCount, PhotoClassifier.classify(signals),
                sharpness = metrics.sharpness,
                dhash = metrics.dhash,
                pixels = photo.width.toLong() * photo.height,
            )
        } finally {
            bitmap.recycle()
        }
    }

    fun close() {
        faceDetector.close()
        embedder.close()
        labeler.close()
        recognizer.close()
    }

    // ---------------- Kalite ölçüleri ----------------

    private class Metrics(val sharpness: Float, val mean: Float, val std: Float, val dhash: Long)

    private fun luma(p: Int): Int =
        (299 * ((p shr 16) and 0xFF) + 587 * ((p shr 8) and 0xFF) + 114 * (p and 0xFF)) / 1000

    private fun grayOf(src: Bitmap, w: Int, h: Int): IntArray {
        val scaled = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        scaled.getPixels(px, 0, w, 0, 0, w, h)
        if (scaled !== src) scaled.recycle()
        return IntArray(px.size) { luma(px[it]) }
    }

    private fun computeMetrics(bitmap: Bitmap): Metrics {
        val gw = 256
        val gh = max(3, bitmap.height * gw / max(1, bitmap.width))
        val gray = grayOf(bitmap, gw, gh)
        return Metrics(
            sharpness = ImageMetrics.sharpness(gray, gw, gh),
            mean = ImageMetrics.mean(gray),
            std = ImageMetrics.std(gray),
            dhash = ImageMetrics.dHashFromGray(gray, gw, gh),
        )
    }

    // ---------------- Üstveri (EXIF) ----------------

    private class Meta(val hasCamera: Boolean, val lat: Double?, val lon: Double?)

    private fun readMeta(photo: PhotoItem): Meta {
        val canLocate = Build.VERSION.SDK_INT >= 29 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        // Konum bilgisi, orijinal dosya istenmezse Android tarafından silinir
        val uri = if (canLocate) MediaStore.setRequireOriginal(photo.uri) else photo.uri
        return try {
            readExif(uri)
        } catch (e: Exception) {
            if (canLocate) runCatching { readExif(photo.uri) }.getOrElse { Meta(false, null, null) }
            else Meta(false, null, null)
        }
    }

    private fun readExif(uri: Uri): Meta =
        context.contentResolver.openInputStream(uri)!!.use { stream ->
            val exif = ExifInterface(stream)
            val ll = exif.latLong
            val valid = ll != null && !(ll[0] == 0.0 && ll[1] == 0.0)
            Meta(
                hasCamera = !exif.getAttribute(ExifInterface.TAG_MAKE).isNullOrBlank() ||
                    !exif.getAttribute(ExifInterface.TAG_MODEL).isNullOrBlank(),
                lat = if (valid) ll!![0] else null,
                lon = if (valid) ll!![1] else null,
            )
        }

    // ---------------- Yüzler ----------------

    private suspend fun detectFaces(photo: PhotoItem, bitmap: Bitmap): List<FaceEntity> {
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val faces = faceDetector.process(InputImage.fromBitmap(bitmap, 0)).awaitResult()
        return withContext(Dispatchers.Default) {
            faces.map { f ->
                val box = f.boundingBox
                val leftEye = f.getLandmark(FaceLandmark.LEFT_EYE)?.position
                val rightEye = f.getLandmark(FaceLandmark.RIGHT_EYE)?.position
                FaceEntity(
                    photoId = photo.id,
                    boxLeft = (box.left / w).coerceIn(0f, 1f),
                    boxTop = (box.top / h).coerceIn(0f, 1f),
                    boxRight = (box.right / w).coerceIn(0f, 1f),
                    boxBottom = (box.bottom / h).coerceIn(0f, 1f),
                    leftEyeX = leftEye?.x?.div(w),
                    leftEyeY = leftEye?.y?.div(h),
                    rightEyeX = rightEye?.x?.div(w),
                    rightEyeY = rightEye?.y?.div(h),
                    embedding = embedOrNull(bitmap, box, leftEye, rightEye)?.toBytes(),
                )
            }
        }
    }

    /** Yüz çok küçükse (güvenilir embedding çıkmaz) null döner. */
    private fun embedOrNull(src: Bitmap, box: Rect, eyeA: PointF?, eyeB: PointF?): FloatArray? {
        // Gözleri soldan sağa sırala (ML Kit'in "sol/sağ" tanımına bağımlı kalmamak için)
        val eyes: Pair<PointF, PointF>? =
            if (eyeA != null && eyeB != null) {
                if (eyeA.x <= eyeB.x) eyeA to eyeB else eyeB to eyeA
            } else null

        if (eyes != null) {
            if (hypot(eyes.second.x - eyes.first.x, eyes.second.y - eyes.first.y) < MIN_EYE_DIST) return null
        } else if (box.width() < MIN_BOX_SIZE) {
            return null
        }

        val crop = alignedCrop(src, box, eyes)
        return try {
            embedder.embed(crop)
        } finally {
            crop.recycle()
        }
    }

    /**
     * 112x112 hizalanmış yüz: gözler yatay, göz mesafesi 35 px, göz orta noktası (56, 52).
     * (ArcFace/MobileFaceNet'in eğitimde kullandığı standart yerleşim.)
     */
    private fun alignedCrop(src: Bitmap, box: Rect, eyes: Pair<PointF, PointF>?): Bitmap {
        val size = FaceEmbedder.SIZE
        val matrix = Matrix()
        if (eyes != null) {
            val (l, r) = eyes
            val mx = (l.x + r.x) / 2f
            val my = (l.y + r.y) / 2f
            val dx = r.x - l.x
            val dy = r.y - l.y
            val angle = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
            val scale = 35f / hypot(dx, dy)
            matrix.postTranslate(-mx, -my)
            matrix.postRotate(-angle)
            matrix.postScale(scale, scale)
            matrix.postTranslate(size / 2f, 52f)
        } else {
            val side = max(box.width(), box.height()) * 1.3f
            val scale = size / side
            matrix.postTranslate(-box.exactCenterX(), -box.exactCenterY())
            matrix.postScale(scale, scale)
            matrix.postTranslate(size / 2f, size / 2f)
        }
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    // ---------------- Görüntü çözme ----------------

    /** Küçültülmüş ve EXIF yönüne göre döndürülmüş bitmap. */
    private fun decodeUpright(uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2

        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null

        val orientation = runCatching {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            else -> return decoded
        }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private companion object {
        const val MAX_SIDE = 1280
        const val MIN_EYE_DIST = 16f   // px (küçültülmüş görüntüde)
        const val MIN_BOX_SIZE = 56    // px, göz bulunamazsa

        val SCREENSHOT_HINTS = listOf("screenshot", "ekran gör", "ekran_gör", "ekran-gör")
        val MESSAGING_HINTS = listOf(
            "whatsapp", "telegram", "messenger", "signal", "viber", "snapchat", "instagram", "twitter", "wechat",
        )
        val WA_NAME = Regex("-wa\\d+")
    }
}

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
}
