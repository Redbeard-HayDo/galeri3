package com.example.fotografduzenleyici.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.fotografduzenleyici.R
import com.example.fotografduzenleyici.data.PhotoItem
import com.example.fotografduzenleyici.data.db.AlbumSummary
import com.example.fotografduzenleyici.data.db.PersonSummary
import com.example.fotografduzenleyici.scan.FolderNames
import com.example.fotografduzenleyici.scan.PhotoTags

class GalleryActions(
    val onRequestPermission: () -> Unit,
    val onStartScan: () -> Unit,
    val onCancelScan: () -> Unit,
    val onToggleFilter: () -> Unit,
    val onResetScan: () -> Unit,
    val onSelectPerson: (Long?) -> Unit,
    val onRenamePerson: (Long, String) -> Unit,
    val onMergePersons: (Long, Long) -> Unit,
    val onToggleAutoScan: (Boolean) -> Unit,
    val onSelectAlbum: (String?) -> Unit,
    val onShowPreview: () -> Unit,
    val onDismissPreview: () -> Unit,
    val onApplyPlan: () -> Unit,
    val onToggleFolder: (String, Boolean) -> Unit,
    val onSetIncludeReceived: (Boolean) -> Unit,
    val onUndo: () -> Unit,
    val onDismissResult: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    hasPermission: Boolean,
    state: GalleryState,
    actions: GalleryActions,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val inDetail = (tab == 1 && state.selectedPersonId != null) || (tab == 2 && state.selectedAlbumTag != null)
    BackHandler(enabled = inDetail) {
        if (tab == 2) actions.onSelectAlbum(null) else actions.onSelectPerson(null)
    }

    state.preview?.let { PreviewDialog(it, state.photos, actions) }
    when (val o = state.organize) {
        is OrganizeUi.Applying -> ProgressDialog(o)
        is OrganizeUi.Done -> ResultDialog(o, actions)
        OrganizeUi.Idle -> Unit
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.app_name))
                        if (hasPermission && !state.loading) {
                            Text(
                                stringResource(R.string.photo_count, state.photos.size),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (hasPermission && !state.loading && state.photos.isNotEmpty()) {
                ScanPanel(state, actions)
                TabRow(selectedTabIndex = tab) {
                    Tab(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        text = { Text(stringResource(R.string.tab_photos)) },
                    )
                    Tab(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        text = { Text(stringResource(R.string.tab_people, state.persons.size)) },
                    )
                    Tab(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        text = { Text(stringResource(R.string.tab_albums, state.albums.size)) },
                    )
                }
            }
            Box(Modifier.fillMaxSize()) {
                when {
                    !hasPermission -> PermissionPrompt(actions.onRequestPermission)
                    state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    state.photos.isEmpty() -> Text(
                        stringResource(R.string.empty_gallery),
                        modifier = Modifier.align(Alignment.Center),
                    )
                    tab == 1 -> PeopleTab(state, actions)
                    tab == 2 -> AlbumsTab(state, actions)
                    state.visiblePhotos.isEmpty() -> Text(
                        stringResource(R.string.no_faces_yet),
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        textAlign = TextAlign.Center,
                    )
                    else -> PhotoGrid(state.visiblePhotos, state.faceCounts)
                }
            }
        }
    }
}

@Composable
private fun ScanPanel(state: GalleryState, actions: GalleryActions) {
    val scan = state.scan
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(
            stringResource(R.string.scan_status, state.scannedCount, state.photos.size, state.totalFaces),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (scan.running) {
            if (scan.clustering) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                Text(
                    stringResource(R.string.clustering),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            } else {
                LinearProgressIndicator(
                    progress = { if (scan.total == 0) 0f else scan.done / scan.total.toFloat() },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Text(
                    stringResource(R.string.scan_progress, scan.done, scan.total),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Row(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (scan.running) {
                OutlinedButton(onClick = actions.onCancelScan, enabled = !scan.clustering) {
                    Text(stringResource(R.string.scan_stop))
                }
            } else {
                Button(onClick = actions.onStartScan) {
                    Text(
                        stringResource(
                            if (state.scannedCount == 0) R.string.scan_start else R.string.scan_continue
                        )
                    )
                }
            }
            FilterChip(
                selected = state.onlyWithFaces,
                onClick = actions.onToggleFilter,
                label = { Text(stringResource(R.string.filter_faces)) },
            )
            if (!scan.running && state.scannedCount > 0) {
                OutlinedButton(onClick = actions.onResetScan) { Text(stringResource(R.string.scan_reset)) }
            }
        }
        if (!scan.running && (state.albums.isNotEmpty() || state.canUndo)) {
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.albums.isNotEmpty()) {
                    Button(onClick = actions.onShowPreview) { Text(stringResource(R.string.organize_button)) }
                }
                if (state.canUndo) {
                    OutlinedButton(onClick = actions.onUndo) { Text(stringResource(R.string.undo_button)) }
                }
            }
        }
        Row(
            modifier = Modifier.padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Switch(checked = state.autoScan, onCheckedChange = actions.onToggleAutoScan)
            Text(
                stringResource(R.string.auto_scan),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
private fun PermissionPrompt(onRequestPermission: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.permission_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.permission_body),
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            textAlign = TextAlign.Center,
        )
        Button(onClick = onRequestPermission) {
            Text(stringResource(R.string.permission_button))
        }
    }
}

@Composable
private fun PhotoGrid(photos: List<PhotoItem>, faceCounts: Map<Long, Int>) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 110.dp),
        contentPadding = PaddingValues(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(photos, key = { it.id }) { photo ->
            Box(Modifier.aspectRatio(1f)) {
                AsyncImage(
                    model = photo.uri,
                    contentDescription = photo.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                val count = faceCounts[photo.id] ?: 0
                if (count > 0) {
                    Text(
                        text = stringResource(R.string.face_badge, count),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

// ---------------- Kişiler sekmesi ----------------

@Composable
private fun PeopleTab(state: GalleryState, actions: GalleryActions) {
    val selected = state.persons.firstOrNull { it.personId == state.selectedPersonId }
    when {
        selected != null -> PersonDetail(selected, state, actions)
        state.persons.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.no_people),
                modifier = Modifier.padding(24.dp),
                textAlign = TextAlign.Center,
            )
        }
        else -> PeopleGrid(state, actions)
    }
}

@Composable
private fun PeopleGrid(state: GalleryState, actions: GalleryActions) {
    val photoById = remember(state.photos) { state.photos.associateBy { it.id } }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 110.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(state.persons, key = { it.personId }) { person ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clickable { actions.onSelectPerson(person.personId) },
            ) {
                FaceThumb(photoById[person.coverPhotoId], person, Modifier.fillMaxWidth().aspectRatio(1f))
                Text(
                    text = person.name ?: stringResource(R.string.person_default, person.personId),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    text = stringResource(R.string.photo_count, person.photoCount),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun FaceThumb(photo: PhotoItem?, person: PersonSummary, modifier: Modifier) {
    if (photo == null) {
        Box(modifier.clip(CircleShape).background(Color.LightGray))
        return
    }
    val context = LocalContext.current
    val request = remember(photo.id, person.boxLeft, person.boxTop, person.boxRight, person.boxBottom) {
        ImageRequest.Builder(context)
            .data(photo.uri)
            .size(400)
            .transformations(
                FaceCropTransformation(person.boxLeft, person.boxTop, person.boxRight, person.boxBottom)
            )
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.clip(CircleShape),
    )
}

@Composable
private fun PersonDetail(person: PersonSummary, state: GalleryState, actions: GalleryActions) {
    var renaming by remember { mutableStateOf(false) }
    var merging by remember { mutableStateOf(false) }
    var text by remember(person.personId, person.name) { mutableStateOf(person.name ?: "") }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { actions.onSelectPerson(null) }) {
                Text(stringResource(R.string.back))
            }
            Text(
                text = person.name ?: stringResource(R.string.person_default, person.personId),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { merging = true }) { Text(stringResource(R.string.merge)) }
            TextButton(onClick = { renaming = true }) { Text(stringResource(R.string.rename)) }
        }
        PhotoGrid(state.selectedPersonPhotos, state.faceCounts)
    }

    if (renaming) {
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text(stringResource(R.string.rename_title)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    actions.onRenamePerson(person.personId, text)
                    renaming = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (merging) {
        val photoById = remember(state.photos) { state.photos.associateBy { it.id } }
        val others = state.persons.filter { it.personId != person.personId }
        AlertDialog(
            onDismissRequest = { merging = false },
            title = { Text(stringResource(R.string.merge_title)) },
            text = {
                if (others.isEmpty()) {
                    Text(stringResource(R.string.merge_none))
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(others, key = { it.personId }) { other ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        actions.onMergePersons(person.personId, other.personId)
                                        merging = false
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FaceThumb(photoById[other.coverPhotoId], other, Modifier.size(48.dp))
                                Column(Modifier.padding(start = 12.dp)) {
                                    Text(other.name ?: stringResource(R.string.person_default, other.personId))
                                    Text(
                                        stringResource(R.string.photo_count, other.photoCount),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { merging = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

// ---------------- Albümler sekmesi ----------------

@Composable
private fun albumTitle(tag: String): String = when {
    tag == PhotoTags.SCREENSHOT -> stringResource(R.string.album_screenshot)
    tag == PhotoTags.DOCUMENT -> stringResource(R.string.album_document)
    tag == PhotoTags.MEME -> stringResource(R.string.album_meme)
    tag == PhotoTags.RECEIVED -> stringResource(R.string.album_received)
    tag == PhotoTags.LANDSCAPE -> stringResource(R.string.album_landscape)
    tag == PhotoTags.LANDMARK -> stringResource(R.string.album_landmark)
    tag == PhotoTags.TRASH -> stringResource(R.string.album_trash)
    tag.startsWith(PhotoTags.COUNTRY_PREFIX) -> tag.removePrefix(PhotoTags.COUNTRY_PREFIX)
    else -> tag
}

@Composable
private fun AlbumsTab(state: GalleryState, actions: GalleryActions) {
    val selected = state.albums.firstOrNull { it.tag == state.selectedAlbumTag }
    when {
        selected != null -> AlbumDetail(selected, state, actions)
        state.albums.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.no_albums),
                modifier = Modifier.padding(24.dp),
                textAlign = TextAlign.Center,
            )
        }
        else -> AlbumsGrid(state, actions)
    }
}

@Composable
private fun AlbumsGrid(state: GalleryState, actions: GalleryActions) {
    val photoById = remember(state.photos) { state.photos.associateBy { it.id } }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 150.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(state.albums, key = { it.tag }) { album ->
            Column(Modifier.clickable { actions.onSelectAlbum(album.tag) }) {
                val cover = photoById[album.coverPhotoId]
                val shape = RoundedCornerShape(12.dp)
                if (cover != null) {
                    AsyncImage(
                        model = cover.uri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1.2f).clip(shape),
                    )
                } else {
                    Box(Modifier.fillMaxWidth().aspectRatio(1.2f).clip(shape).background(Color.LightGray))
                }
                Text(
                    text = albumTitle(album.tag),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    text = stringResource(R.string.photo_count, album.photoCount),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun AlbumDetail(album: AlbumSummary, state: GalleryState, actions: GalleryActions) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { actions.onSelectAlbum(null) }) { Text(stringResource(R.string.back)) }
            Text(
                text = albumTitle(album.tag),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.photo_count, album.photoCount),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(end = 12.dp),
            )
        }
        PhotoGrid(state.selectedAlbumPhotos, state.faceCounts)
    }
}

// ---------------- Düzenleme önizlemesi ve sonuç pencereleri ----------------

@Composable
private fun PreviewDialog(preview: PlanPreview, photos: List<PhotoItem>, actions: GalleryActions) {
    val photoById = remember(photos) { photos.associateBy { it.id } }
    val blurry = stringResource(R.string.reason_blurry)
    val dark = stringResource(R.string.reason_dark)
    val duplicate = stringResource(R.string.reason_duplicate)
    val reasonsText = preview.trashReasons.entries.joinToString(" · ") { (k, v) ->
        val label = when (k) {
            PhotoTags.REASON_BLURRY -> blurry
            PhotoTags.REASON_DARK -> dark
            PhotoTags.REASON_DUPLICATE -> duplicate
            else -> k
        }
        "$label $v"
    }

    AlertDialog(
        onDismissRequest = actions.onDismissPreview,
        title = { Text(stringResource(R.string.preview_title)) },
        text = {
            Column {
                Text(stringResource(R.string.preview_safety), style = MaterialTheme.typography.bodySmall)
                if (!preview.supported) {
                    Text(
                        stringResource(R.string.preview_unsupported),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (preview.folders.isEmpty()) {
                    Text(stringResource(R.string.preview_empty), modifier = Modifier.padding(top = 12.dp))
                } else {
                    LazyColumn(Modifier.heightIn(max = 300.dp).padding(top = 8.dp)) {
                        items(preview.folders, key = { it.name }) { folder ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = folder.enabled,
                                    onCheckedChange = { actions.onToggleFolder(folder.name, it) },
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        folder.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        stringResource(R.string.photo_count, folder.count),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    if (folder.name == FolderNames.TRASH && reasonsText.isNotEmpty()) {
                                        Text(reasonsText, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    folder.sampleIds.forEach { id ->
                                        AsyncImage(
                                            model = photoById[id]?.uri,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (preview.receivedCount > 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Switch(checked = preview.includeReceived, onCheckedChange = actions.onSetIncludeReceived)
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(
                                stringResource(R.string.include_received, preview.receivedCount),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                stringResource(R.string.include_received_warning),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = actions.onApplyPlan,
                enabled = preview.supported && preview.totalMoves > 0,
            ) { Text(stringResource(R.string.preview_accept, preview.totalMoves)) }
        },
        dismissButton = {
            TextButton(onClick = actions.onDismissPreview) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun ProgressDialog(o: OrganizeUi.Applying) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(if (o.undo) R.string.undoing else R.string.moving)) },
        text = {
            Column {
                LinearProgressIndicator(
                    progress = { if (o.total == 0) 0f else o.done / o.total.toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("${o.done} / ${o.total}", modifier = Modifier.padding(top = 8.dp))
                Text(
                    stringResource(R.string.moving_hint),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun ResultDialog(o: OrganizeUi.Done, actions: GalleryActions) {
    AlertDialog(
        onDismissRequest = actions.onDismissResult,
        title = {
            Text(stringResource(if (o.undo) R.string.result_title_undo else R.string.result_title))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (o.cancelled) Text(stringResource(R.string.result_cancelled))
                Text(stringResource(if (o.undo) R.string.result_undone else R.string.result_moved, o.moved))
                if (o.failed > 0) Text(stringResource(R.string.result_failed, o.failed))
                Text(stringResource(R.string.result_videos_safe), style = MaterialTheme.typography.bodySmall)
                if (!o.undo && o.moved > 0) {
                    Text(stringResource(R.string.result_trash_hint), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = actions.onDismissResult) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = {
            if (!o.undo && o.moved > 0) {
                TextButton(onClick = actions.onUndo) { Text(stringResource(R.string.undo_button)) }
            }
        },
    )
}

