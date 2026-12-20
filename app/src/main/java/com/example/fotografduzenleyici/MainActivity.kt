package com.example.fotografduzenleyici

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.fotografduzenleyici.ui.GalleryActions
import com.example.fotografduzenleyici.ui.GalleryScreen
import com.example.fotografduzenleyici.ui.GalleryViewModel
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: GalleryViewModel by viewModels()

    /** Android 11+: fotoğrafları taşımak için sistemin "değişiklik izni" penceresinin sonucu. */
    private val writeLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        viewModel.onWriteResult(result.resultCode == RESULT_OK)
    }

    private fun launchWriteRequest(uris: List<Uri>) {
        if (Build.VERSION.SDK_INT < 30) {
            viewModel.onWriteResult(false)
            return
        }
        try {
            val request = MediaStore.createWriteRequest(contentResolver, uris)
            writeLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        } catch (e: Exception) {
            viewModel.onWriteResult(false)
        }
    }

    private val photoPermission: String
        get() = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    /** Konum izni isteğe bağlıdır; verilmezse yalnızca ülke albümleri oluşmaz. */
    private fun needsLocationPermission() =
        Build.VERSION.SDK_INT >= 29 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_MEDIA_LOCATION) !=
            PackageManager.PERMISSION_GRANTED

    private fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 29) arrayOf(photoPermission, Manifest.permission.ACCESS_MEDIA_LOCATION)
        else arrayOf(photoPermission)

    private fun isGranted() =
        ContextCompat.checkSelfPermission(this, photoPermission) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                for (uris in viewModel.writeRequests) launchWriteRequest(uris)
            }
        }
        setContent {
            MaterialTheme {
                var hasPermission by remember { mutableStateOf(isGranted()) }
                val launcher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { hasPermission = isGranted() }

                // Android 13+: tarama bildirimi için izin iste (verilmezse tarama yine çalışır)
                val notificationLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { }

                LaunchedEffect(hasPermission) {
                    if (hasPermission) {
                        viewModel.load()
                        if (needsLocationPermission()) {
                            launcher.launch(arrayOf(Manifest.permission.ACCESS_MEDIA_LOCATION))
                        }
                    }
                }

                val state by viewModel.state.collectAsStateWithLifecycle()
                val actions = remember {
                    GalleryActions(
                        onRequestPermission = { launcher.launch(requiredPermissions()) },
                        onStartScan = {
                            if (Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(
                                    this@MainActivity, Manifest.permission.POST_NOTIFICATIONS
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            viewModel.startScan()
                        },
                        onCancelScan = viewModel::cancelScan,
                        onToggleFilter = viewModel::toggleOnlyWithFaces,
                        onResetScan = viewModel::resetScan,
                        onSelectPerson = viewModel::selectPerson,
                        onRenamePerson = viewModel::renamePerson,
                        onMergePersons = viewModel::mergePersons,
                        onToggleAutoScan = viewModel::setAutoScan,
                        onSelectAlbum = viewModel::selectAlbum,
                        onShowPreview = viewModel::showPreview,
                        onDismissPreview = viewModel::dismissPreview,
                        onApplyPlan = viewModel::applyPlan,
                        onToggleFolder = viewModel::setFolderEnabled,
                        onSetIncludeReceived = viewModel::setIncludeReceived,
                        onUndo = viewModel::undoLastOrganize,
                        onDismissResult = viewModel::dismissResult,
                    )
                }
                GalleryScreen(hasPermission = hasPermission, state = state, actions = actions)
            }
        }
    }
}
