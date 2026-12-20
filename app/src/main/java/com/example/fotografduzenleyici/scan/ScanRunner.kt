package com.example.fotografduzenleyici.scan

import android.content.Context
import android.util.Log
import com.example.fotografduzenleyici.data.PhotoRepository
import com.example.fotografduzenleyici.data.db.AppDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Analiz + gruplama işini yapar. Aynı anda yalnızca bir tarama çalışır
 * (elle başlatılan ve otomatik tarama çakışmasın diye). İlerleme her fotoğraftan
 * sonra veritabanına yazıldığı için iş yarıda kesilirse kaldığı yerden devam eder.
 *
 * İki tür iş vardır: hiç taranmamış fotoğraflar (yüz + tür), ve daha önce yalnızca yüzleri
 * taranmış fotoğraflar (sadece tür analizi; yüzler ve kişiler korunur).
 */
object ScanRunner {
    private const val TAG = "ScanRunner"
    private val mutex = Mutex()

    /** Bir tarama sonuna kadar (iptal edilmeden) bittiğinde sinyal verir; arayüz önizlemeyi buna göre açar. */
    val completed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Çalışan bir tarama varsa bitmesini bekler, sonra [block]'u tek başına çalıştırır. */
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    suspend fun run(
        context: Context,
        onProgress: suspend (done: Int, total: Int) -> Unit,
        onClustering: suspend (done: Int, total: Int) -> Unit,
    ) = mutex.withLock {
        val app = context.applicationContext
        val db = AppDatabase.get(app)
        val dao = db.photoDao()

        val scans = dao.allScans()
        val scannedIds = scans.mapTo(HashSet()) { it.photoId }
        val outdatedIds = scans.filter { it.analysisVersion < ANALYSIS_VERSION }.mapTo(HashSet()) { it.photoId }
        val knownFaces = scans.associate { it.photoId to it.faceCount }
        val todo = PhotoRepository(app).loadPhotos().filter { it.id !in scannedIds || it.id in outdatedIds }

        val analyzer = PhotoAnalyzer(app)
        var done = 0
        var finishedAll = false
        try {
            onProgress(0, todo.size)
            for (photo in todo) {
                currentCoroutineContext().ensureActive()
                try {
                    val result = analyzer.analyze(
                        photo,
                        wantFaces = photo.id !in scannedIds,
                        knownFaceCount = knownFaces[photo.id] ?: 0,
                    )
                    dao.saveAnalysis(
                        photo.id, result.faces, result.faceCount, result.tags,
                        ANALYSIS_VERSION, result.sharpness, result.dhash, result.pixels,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Taranamadı: ${photo.displayName}", e)
                }
                done++
                onProgress(done, todo.size)
            }
            finishedAll = true
        } finally {
            // Durdurulsa bile o ana kadar bulunan yüzler gruplanır.
            withContext(NonCancellable) {
                runCatching { onClustering(done, todo.size) }
                try {
                    FaceClusterer(db).run()
                } catch (e: Exception) {
                    Log.w(TAG, "Gruplama başarısız", e)
                }
                try {
                    val rows = dao.hashRows().map { DupItem(it.photoId, it.dhash, it.sharpness ?: 0f, it.pixels ?: 0L) }
                    dao.replaceDuplicateTags(DuplicateFinder.findRedundant(rows).toList())
                } catch (e: Exception) {
                    Log.w(TAG, "Kopya taraması başarısız", e)
                }
                analyzer.close()
                if (finishedAll) completed.tryEmit(Unit)
            }
        }
    }
}
