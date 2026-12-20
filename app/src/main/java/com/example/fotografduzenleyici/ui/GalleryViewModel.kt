package com.example.fotografduzenleyici.ui

import android.app.Application
import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.example.fotografduzenleyici.data.PhotoItem
import com.example.fotografduzenleyici.data.PhotoRepository
import com.example.fotografduzenleyici.data.db.AlbumSummary
import com.example.fotografduzenleyici.data.db.AppDatabase
import com.example.fotografduzenleyici.data.db.PersonSummary
import com.example.fotografduzenleyici.scan.FolderNames
import com.example.fotografduzenleyici.scan.OrganizePlanner
import com.example.fotografduzenleyici.scan.PhotoTags
import com.example.fotografduzenleyici.scan.PlanPhoto
import com.example.fotografduzenleyici.scan.PlannedMove
import com.example.fotografduzenleyici.scan.ScanRunner
import com.example.fotografduzenleyici.scan.ScanScheduler
import com.example.fotografduzenleyici.scan.ScanWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ScanProgress(
    val running: Boolean = false,
    val clustering: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
)

/** Önizlemedeki bir klasör satırı. */
data class PlanFolder(val name: String, val count: Int, val sampleIds: List<Long>, val enabled: Boolean)

/** "Kabul edersen galeri şöyle düzenlenecek" önizlemesi. Bu aşamada hiçbir dosyaya dokunulmamıştır. */
data class PlanPreview(
    val folders: List<PlanFolder>,
    /** Seçili (işaretli) klasörlerde taşınacak toplam fotoğraf. */
    val totalMoves: Int,
    /** "Silinecekler" içindeki nedenler: etiket -> adet */
    val trashReasons: Map<String, Int>,
    val receivedCount: Int,
    val includeReceived: Boolean,
    /** Gerçek klasöre taşıma Android 11+ gerektirir. */
    val supported: Boolean,
)

sealed interface OrganizeUi {
    data object Idle : OrganizeUi
    data class Applying(val done: Int, val total: Int, val undo: Boolean) : OrganizeUi
    data class Done(val moved: Int, val failed: Int, val undo: Boolean, val cancelled: Boolean) : OrganizeUi
}

data class GalleryState(
    val loading: Boolean = false,
    val photos: List<PhotoItem> = emptyList(),
    /** photoId -> bulunan yüz sayısı (yalnızca taranmış fotoğraflar). */
    val faceCounts: Map<Long, Int> = emptyMap(),
    val scan: ScanProgress = ScanProgress(),
    val onlyWithFaces: Boolean = false,
    val persons: List<PersonSummary> = emptyList(),
    val selectedPersonId: Long? = null,
    val selectedPersonPhotoIds: Set<Long> = emptySet(),
    val autoScan: Boolean = true,
    val albums: List<AlbumSummary> = emptyList(),
    val selectedAlbumTag: String? = null,
    val selectedAlbumPhotoIds: Set<Long> = emptySet(),
    val preview: PlanPreview? = null,
    val organize: OrganizeUi = OrganizeUi.Idle,
    val canUndo: Boolean = false,
) {
    val visiblePhotos: List<PhotoItem>
        get() = if (onlyWithFaces) photos.filter { (faceCounts[it.id] ?: 0) > 0 } else photos
    val selectedPersonPhotos: List<PhotoItem>
        get() = photos.filter { it.id in selectedPersonPhotoIds }
    val selectedAlbumPhotos: List<PhotoItem>
        get() = photos.filter { it.id in selectedAlbumPhotoIds }
    val scannedCount: Int get() = photos.count { it.id in faceCounts }
    val totalFaces: Int get() = faceCounts.values.sum()
}

@OptIn(ExperimentalCoroutinesApi::class)
class GalleryViewModel(private val app: Application) : AndroidViewModel(app) {
    private val repository = PhotoRepository(app)
    private val dao = AppDatabase.get(app).photoDao()
    private val prefs = app.getSharedPreferences("settings", Application.MODE_PRIVATE)

    private val loading = MutableStateFlow(false)
    private val photos = MutableStateFlow<List<PhotoItem>>(emptyList())
    private val onlyWithFaces = MutableStateFlow(false)
    private val selectedPersonId = MutableStateFlow<Long?>(null)
    private val autoScan = MutableStateFlow(prefs.getBoolean(KEY_AUTO_SCAN, true))
    private val selectedAlbumTag = MutableStateFlow<String?>(null)

    // Düzenleme (taşıma) akışı
    private val previewData = MutableStateFlow<PlanPreview?>(null)
    private val organizeUi = MutableStateFlow<OrganizeUi>(OrganizeUi.Idle)
    private val includeReceived = MutableStateFlow(false)
    private val excludedFolders = MutableStateFlow<Set<String>>(emptySet())
    private var allMoves: List<PlannedMove> = emptyList()

    /** Activity bu kanalı dinler ve her paket için sistemin "değişiklik izni" penceresini açar. */
    val writeRequests = Channel<List<Uri>>(Channel.BUFFERED)

    private val faceCounts = dao.observeScans().map { list -> list.associate { it.photoId to it.faceCount } }
    private val persons = dao.observePersons()
    private val personPhotoIds = selectedPersonId.flatMapLatest { id ->
        if (id == null) flowOf(emptySet()) else dao.observePersonPhotoIds(id).map { it.toSet() }
    }

    /** Sabit türler önce, sonra ülkeler (fotoğraf sayısına göre), en sonda silinmesi önerilenler. */
    private val albums = dao.observeAlbums().map { list ->
        val fixed = PhotoTags.ORDER.mapNotNull { tag -> list.firstOrNull { it.tag == tag } }
        val countries = list.filter { it.tag.startsWith(PhotoTags.COUNTRY_PREFIX) }
            .sortedWith(compareByDescending<AlbumSummary> { it.photoCount }.thenBy { it.tag })
        fixed + countries + listOfNotNull(list.firstOrNull { it.tag == PhotoTags.TRASH })
    }
    private val albumPhotoIds = selectedAlbumTag.flatMapLatest { tag ->
        if (tag == null) flowOf(emptySet()) else dao.observeAlbumPhotoIds(tag).map { it.toSet() }
    }

    /** İlerleme WorkManager'dan okunur; uygulama kapanıp açılsa bile doğru gösterilir. */
    private val scan = WorkManager.getInstance(app)
        .getWorkInfosForUniqueWorkFlow(ScanScheduler.UNIQUE_SCAN)
        .map { infos ->
            val active = infos.firstOrNull { !it.state.isFinished }
            if (active == null) {
                ScanProgress()
            } else {
                ScanProgress(
                    running = true,
                    clustering = active.progress.getBoolean(ScanWorker.P_CLUSTERING, false),
                    done = active.progress.getInt(ScanWorker.P_DONE, 0),
                    total = active.progress.getInt(ScanWorker.P_TOTAL, 0),
                )
            }
        }

    private val base = combine(loading, photos, faceCounts, scan, onlyWithFaces) { l, p, f, s, o ->
        GalleryState(loading = l, photos = p, faceCounts = f, scan = s, onlyWithFaces = o)
    }

    private class PeopleBits(
        val persons: List<PersonSummary>,
        val selected: Long?,
        val photoIds: Set<Long>,
        val auto: Boolean,
    )

    private class AlbumBits(val albums: List<AlbumSummary>, val selected: String?, val photoIds: Set<Long>)

    private class OrgBits(val preview: PlanPreview?, val organize: OrganizeUi, val canUndo: Boolean)

    private val peopleBits = combine(persons, selectedPersonId, personPhotoIds, autoScan) { p, sel, ids, auto ->
        PeopleBits(p, sel, ids, auto)
    }
    private val albumBits = combine(albums, selectedAlbumTag, albumPhotoIds) { a, sel, ids ->
        AlbumBits(a, sel, ids)
    }
    private val orgBits = combine(previewData, organizeUi, dao.observeMoveLogCount()) { p, o, n ->
        OrgBits(p, o, n > 0)
    }

    val state: StateFlow<GalleryState> = combine(base, peopleBits, albumBits, orgBits) { b, p, a, o ->
        b.copy(
            persons = p.persons, selectedPersonId = p.selected, selectedPersonPhotoIds = p.photoIds, autoScan = p.auto,
            albums = a.albums, selectedAlbumTag = a.selected, selectedAlbumPhotoIds = a.photoIds,
            preview = o.preview, organize = o.organize, canUndo = o.canUndo,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GalleryState())

    init {
        // Daha önce tarama başlatılmışsa otomatik taramanın planı (açıksa) güncel kalsın.
        if (prefs.getBoolean(KEY_SCAN_STARTED, false)) ScanScheduler.setAuto(app, autoScan.value)

        // Sınıflandırma sonuna kadar bitince galerinin nasıl düzenleneceğini önizle.
        viewModelScope.launch {
            ScanRunner.completed.collect {
                photos.value = repository.loadPhotos()
                buildPreview(showIfEmpty = false)
            }
        }
    }

    fun load() {
        viewModelScope.launch {
            loading.value = true
            photos.value = repository.loadPhotos()
            loading.value = false
        }
    }

    fun toggleOnlyWithFaces() = onlyWithFaces.update { !it }

    fun selectPerson(id: Long?) {
        selectedPersonId.value = id
    }

    fun selectAlbum(tag: String?) {
        selectedAlbumTag.value = tag
    }

    fun renamePerson(id: Long, name: String) {
        viewModelScope.launch { dao.renamePerson(id, name.trim().ifEmpty { null }) }
    }

    /** [fromId] kişisini [intoId] ile birleştirir; birleşmiş kişiyi açık bırakır. */
    fun mergePersons(fromId: Long, intoId: Long) {
        viewModelScope.launch {
            dao.mergePersons(fromId, intoId)
            selectedPersonId.value = intoId
        }
    }

    // ---------------- Tarama ----------------

    fun startScan() {
        prefs.edit().putBoolean(KEY_SCAN_STARTED, true).apply()
        ScanScheduler.startNow(app)
        ScanScheduler.setAuto(app, autoScan.value)
    }

    fun cancelScan() = ScanScheduler.cancelNow(app)

    fun setAutoScan(enabled: Boolean) {
        autoScan.value = enabled
        prefs.edit().putBoolean(KEY_AUTO_SCAN, enabled).apply()
        if (prefs.getBoolean(KEY_SCAN_STARTED, false) || !enabled) ScanScheduler.setAuto(app, enabled)
    }

    /** Tüm tarama ve kişi sonuçlarını siler (test ederken işe yarar). Taşıma kaydı (Geri al) korunur. */
    fun resetScan() {
        viewModelScope.launch {
            ScanScheduler.cancelNow(app)
            selectedPersonId.value = null
            selectedAlbumTag.value = null
            // Çalışan tarama varsa bitmesini bekle, sonra sil.
            ScanRunner.exclusive { dao.clearAll() }
        }
    }

    // ---------------- Önizleme ----------------

    fun showPreview() {
        viewModelScope.launch { buildPreview(showIfEmpty = true) }
    }

    fun dismissPreview() {
        previewData.value = null
        excludedFolders.value = emptySet()
    }

    fun setFolderEnabled(name: String, enabled: Boolean) {
        excludedFolders.update { if (enabled) it - name else it + name }
        viewModelScope.launch { buildPreview(showIfEmpty = true) }
    }

    fun setIncludeReceived(include: Boolean) {
        includeReceived.value = include
        viewModelScope.launch { buildPreview(showIfEmpty = true) }
    }

    /** Planı hesaplar ve önizlemeyi gösterir. Hiçbir dosyaya dokunmaz. */
    private suspend fun buildPreview(showIfEmpty: Boolean) {
        val byPhoto = dao.allTags().groupBy({ it.photoId }, { it.tag }).mapValues { it.value.toSet() }
        val planPhotos = photos.value.mapNotNull { p -> byPhoto[p.id]?.let { PlanPhoto(p.id, p.relativePath, it) } }
        val moves = OrganizePlanner.plan(planPhotos, includeReceived.value)
        allMoves = moves
        if (moves.isEmpty() && !showIfEmpty) return

        val excluded = excludedFolders.value
        val grouped = moves.groupBy { it.folder }
        val folders = grouped.entries
            .sortedWith(
                compareBy<Map.Entry<String, List<PlannedMove>>> { FolderNames.sortIndex(it.key) }.thenBy { it.key }
            )
            .map { (name, list) -> PlanFolder(name, list.size, list.take(3).map { it.photoId }, name !in excluded) }
        val reasons = grouped[FolderNames.TRASH].orEmpty()
            .flatMap { byPhoto[it.photoId].orEmpty() }
            .filter { it.startsWith(PhotoTags.REASON_PREFIX) }
            .groupingBy { it }
            .eachCount()
        previewData.value = PlanPreview(
            folders = folders,
            totalMoves = moves.count { it.folder !in excluded },
            trashReasons = reasons,
            receivedCount = planPhotos.count { PhotoTags.RECEIVED in it.tags },
            includeReceived = includeReceived.value,
            supported = Build.VERSION.SDK_INT >= 30,
        )
    }

    // ---------------- Taşıma (yalnızca RESİMLER; hiçbir şey silinmez) ----------------

    private class MoveJob(val items: List<PlannedMove>, val undo: Boolean) {
        var index = 0
        var chunk: List<PlannedMove> = emptyList()
        var moved = 0
        var failed = 0
    }

    private var moveJob: MoveJob? = null

    private fun imageUri(photoId: Long): Uri =
        ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, photoId)

    fun applyPlan() {
        startJob(allMoves.filter { it.folder !in excludedFolders.value }, undo = false)
    }

    /** Uygulamanın taşıdığı her fotoğrafı ilk bulunduğu klasöre geri götürür. */
    fun undoLastOrganize() {
        viewModelScope.launch {
            val logs = dao.allMoveLogs()
            startJob(logs.map { PlannedMove(it.photoId, "", it.originalPath) }, undo = true)
        }
    }

    private fun startJob(items: List<PlannedMove>, undo: Boolean) {
        if (items.isEmpty() || Build.VERSION.SDK_INT < 30 || moveJob != null) return
        moveJob = MoveJob(items, undo)
        previewData.value = null
        excludedFolders.value = emptySet()
        organizeUi.value = OrganizeUi.Applying(0, items.size, undo)
        requestNextChunk()
    }

    /** Sistem, uygulamanın bu fotoğrafları değiştirmesine her paket için kullanıcıdan onay ister. */
    private fun requestNextChunk() {
        val job = moveJob ?: return
        if (job.index >= job.items.size) {
            finishJob(cancelled = false)
            return
        }
        job.chunk = job.items.subList(job.index, minOf(job.index + CHUNK, job.items.size))
        writeRequests.trySend(job.chunk.map { imageUri(it.photoId) })
    }

    fun onWriteResult(granted: Boolean) {
        val job = moveJob ?: return
        if (!granted) {
            finishJob(cancelled = true)
            return
        }
        viewModelScope.launch {
            applyChunk(job)
            job.index += job.chunk.size
            organizeUi.value = OrganizeUi.Applying(job.index, job.items.size, job.undo)
            requestNextChunk()
        }
    }

    private suspend fun applyChunk(job: MoveJob) = withContext(Dispatchers.IO) {
        val resolver = app.contentResolver
        val originals = photos.value.associate { it.id to it.relativePath }
        for (item in job.chunk) {
            val uri = imageUri(item.photoId)
            try {
                // Güvenlik: yalnızca resim dosyaları taşınır. Video ya da başka bir tür asla.
                if (resolver.getType(uri)?.startsWith("image/") != true) {
                    job.failed++
                    continue
                }
                val values = ContentValues().apply { put(MediaStore.MediaColumns.RELATIVE_PATH, item.destPath) }
                if (resolver.update(uri, values, null, null) > 0) {
                    job.moved++
                    if (job.undo) {
                        dao.deleteMoveLog(item.photoId)
                    } else {
                        val original = originals[item.photoId].orEmpty()
                        if (original.isNotEmpty()) dao.recordMove(item.photoId, original, item.destPath)
                    }
                } else {
                    job.failed++
                }
            } catch (e: Exception) {
                Log.w(TAG, "Taşınamadı: ${item.photoId}", e)
                job.failed++
            }
        }
    }

    private fun finishJob(cancelled: Boolean) {
        val job = moveJob ?: return
        moveJob = null
        organizeUi.value = OrganizeUi.Done(job.moved, job.failed, job.undo, cancelled)
        viewModelScope.launch { photos.value = repository.loadPhotos() }
    }

    fun dismissResult() {
        organizeUi.value = OrganizeUi.Idle
    }

    private companion object {
        const val TAG = "GalleryViewModel"
        const val KEY_AUTO_SCAN = "auto_scan"
        const val KEY_SCAN_STARTED = "scan_started"
        /** Tek izin penceresinde istenecek en fazla fotoğraf (Binder boyut sınırına takılmamak için). */
        const val CHUNK = 1500
    }
}
