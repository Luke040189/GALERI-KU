package com.luke040189.galeriku

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.app.WallpaperManager
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.format.DateFormat
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.luke040189.galeriku.ui.theme.GalerikuTheme
import java.util.Date
import java.util.Locale
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

data class GalleryMedia(
    val uri: Uri,
    val name: String,
    val album: String,
    val relativePath: String,
    val mimeType: String,
    val dateAdded: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val isVideo: Boolean
)

data class Album(
    val name: String,
    val coverUri: Uri,
    val count: Int
)

class MainActivity : ComponentActivity() {

    private val viewModel: GalleryViewModel by viewModels { 
        GalleryViewModelFactory(applicationContext) 
    }

    private val hasMediaPermission = mutableStateOf(false)
    private val clearSelectionTrigger = mutableStateOf(0)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            updatePermissionState()
            if (hasMediaPermission.value) {
                viewModel.refreshMedia()
            }
        }
    private val deleteConfirmationLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                clearSelectionTrigger.value += 1
                viewModel.refreshMedia()
            }
        }
    private val legacyDeleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                clearSelectionTrigger.value += 1
                viewModel.refreshMedia()
            }
        }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updatePermissionState()
        if (!hasMediaPermission.value) {
            requestMediaPermission()
        }

        setContent {
            GalerikuTheme {
                val media by viewModel.mediaItems.collectAsStateWithLifecycle()
                val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()

                GalleryScreen(
                    media = media,
                    hasPermission = hasMediaPermission.value,
                    isLoading = isLoading,
                    clearSelectionKey = clearSelectionTrigger.value,
                    onRequestPermission = ::requestMediaPermission,
                    onShare = ::shareMedia,
                    onShareMultiple = ::shareMultipleMedia,
                    onDelete = { requestDelete(listOf(it)) },
                    onDeleteMultiple = ::requestDelete,
                    onSetWallpaper = ::setAsWallpaper
                )
            }
        }
    }
    private fun requestedPermissions(): Array<String> {
        return when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            Build.VERSION.SDK_INT >= 33 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO
            )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
    private fun requestMediaPermission() {
        permissionLauncher.launch(requestedPermissions())
    }
    private fun updatePermissionState() {
        val permissions = requestedPermissions()
        hasMediaPermission.value = permissions.any { permission ->
            ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        }
    }
    private fun shareMedia(media: GalleryMedia) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = media.mimeType.ifBlank { if (media.isVideo) "video/*" else "image/*" }
            putExtra(Intent.EXTRA_STREAM, media.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Bagikan media"))
    }
    private fun shareMultipleMedia(items: List<GalleryMedia>) {
        if (items.isEmpty()) return
        if (items.size == 1) {
            shareMedia(items.first())
            return
        }
        val uris = ArrayList(items.map { it.uri })
        val hasVideo = items.any { it.isVideo }
        val hasImage = items.any { !it.isVideo }
        val mime = when {
            hasImage && hasVideo -> "*/*"
            hasVideo -> "video/*"
            else -> "image/*"
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mime
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Bagikan ${items.size} media"))
    }
    private fun setAsWallpaper(media: GalleryMedia) {
        if (media.isVideo) {
            Toast.makeText(this, "Hanya foto yang bisa dijadikan wallpaper", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val wallpaperManager = WallpaperManager.getInstance(this)
            val intent = wallpaperManager.getCropAndSetWallpaperIntent(media.uri).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (exception: Exception) {
            Toast.makeText(
                this,
                "Tidak bisa membuka pengaturan wallpaper: ${exception.localizedMessage ?: "coba lagi"}",
                Toast.LENGTH_LONG
            ).show()
        }
    }
    private fun requestDelete(items: List<GalleryMedia>) {
        if (items.isEmpty()) return
        val uris = items.map { it.uri }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val pendingIntent: PendingIntent = MediaStore.createDeleteRequest(
                    contentResolver,
                    uris
                )
                deleteConfirmationLauncher.launch(
                    IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                )
            } else {
                val intent = Intent(Intent.ACTION_DELETE).apply { data = uris.first() }
                legacyDeleteLauncher.launch(intent)
            }
        } catch (exception: Exception) {
            Toast.makeText(
                this,
                "Tidak bisa menghapus media: ${exception.localizedMessage ?: "coba lagi"}",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}

class GalleryViewModelFactory(private val context: android.content.Context) : androidx.lifecycle.ViewModelProvider.Factory {
    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(GalleryViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return GalleryViewModel(context) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GalleryScreen(
    media: List<GalleryMedia>,
    hasPermission: Boolean,
    isLoading: Boolean,
    clearSelectionKey: Int,
    onRequestPermission: () -> Unit,
    onShare: (GalleryMedia) -> Unit,
    onShareMultiple: (List<GalleryMedia>) -> Unit,
    onDelete: (GalleryMedia) -> Unit,
    onDeleteMultiple: (List<GalleryMedia>) -> Unit,
    onSetWallpaper: (GalleryMedia) -> Unit
) {
    var currentTab by remember { mutableStateOf(0) }
    var selectedAlbum by remember { mutableStateOf<String?>(null) }
    var searchText by remember { mutableStateOf("") }
    var newestFirst by remember { mutableStateOf(true) }
    var previewMediaIndex by remember { mutableStateOf<Int?>(null) }
    var detailMedia by remember { mutableStateOf<GalleryMedia?>(null) }
    var deleteCandidates by remember { mutableStateOf<List<GalleryMedia>>(emptyList()) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedUris by remember { mutableStateOf<Set<Uri>>(emptySet()) }

    fun exitSelectionMode() {
        isSelectionMode = false
        selectedUris = emptySet()
    }

    fun toggleSelect(uri: Uri) {
        val next = selectedUris.toMutableSet()
        if (next.contains(uri)) next.remove(uri) else next.add(uri)
        selectedUris = next
        if (selectedUris.isEmpty()) {
            isSelectionMode = false
        }
    }

    LaunchedEffect(clearSelectionKey) {
        if (clearSelectionKey > 0) {
            exitSelectionMode()
        }
    }

    val albums = remember(media) {
        media.groupBy { it.album }
            .map { (name, items) -> Album(name, items.first().uri, items.size) }
            .sortedByDescending { it.count }
    }

    val visibleMedia = remember(media, selectedAlbum, searchText, newestFirst) {
        val filtered = media.filter { item ->
            val matchesAlbum = selectedAlbum == null || item.album == selectedAlbum
            val query = searchText.trim().lowercase(Locale.getDefault())
            val matchesSearch = query.isEmpty() || item.name.lowercase(Locale.getDefault()).contains(query)
            matchesAlbum && matchesSearch
        }
        if (newestFirst) filtered.sortedByDescending { it.dateAdded } else filtered.sortedBy { it.dateAdded }
    }

    val selectedMediaList = remember(visibleMedia, selectedUris) {
        visibleMedia.filter { selectedUris.contains(it.uri) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (isSelectionMode) {
                        Text("${selectedUris.size} dipilih")
                    } else {
                        Text(
                            if (selectedAlbum != null) selectedAlbum!!
                            else if (currentTab == 0) "Semua Foto"
                            else "Album"
                        )
                    }
                },
                actions = {
                    if (currentTab == 0 && visibleMedia.isNotEmpty()) {
                        if (isSelectionMode) {
                            TextButton(
                                onClick = {
                                    if (selectedUris.size == visibleMedia.size) {
                                        exitSelectionMode()
                                    } else {
                                        selectedUris = visibleMedia.map { it.uri }.toSet()
                                    }
                                }
                            ) {
                                Text(if (selectedUris.size == visibleMedia.size) "Batal semua" else "Pilih semua")
                            }
                            TextButton(onClick = { exitSelectionMode() }) {
                                Text("Batal")
                            }
                        } else {
                            TextButton(onClick = { isSelectionMode = true }) {
                                Text("Pilih")
                            }
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (isSelectionMode) {
                Surface(
                    tonalElevation = 3.dp,
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { onShareMultiple(selectedMediaList) },
                            enabled = selectedMediaList.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Bagikan (${selectedMediaList.size})")
                        }
                        Button(
                            onClick = { deleteCandidates = selectedMediaList },
                            enabled = selectedMediaList.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Hapus (${selectedMediaList.size})")
                        }
                    }
                }
            } else {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentTab == 0,
                        onClick = { currentTab = 0 },
                        icon = { Icon(Icons.Default.Home, contentDescription = "Foto") },
                        label = { Text("Foto") }
                    )
                    NavigationBarItem(
                        selected = currentTab == 1,
                        onClick = {
                            exitSelectionMode()
                            currentTab = 1
                            selectedAlbum = null
                        },
                        icon = { Icon(Icons.Default.List, contentDescription = "Album") },
                        label = { Text("Album") }
                    )
                }
            }
        }
    ) { padding ->
              if (!hasPermission) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Izin akses foto dan video dibutuhkan untuk menampilkan galeri.")
                Spacer(Modifier.height(12.dp))
                Button(onClick = onRequestPermission) { Text("Izinkan akses") }
            }
        } else if (isLoading) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Memuat galeri...", style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                if (currentTab == 0) {
                    if (selectedAlbum != null && !isSelectionMode) {
                        TextButton(
                            onClick = { selectedAlbum = null },
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            Text("< Kembali ke Album")
                        }
                    }
                    if (!isSelectionMode) {
                        OutlinedTextField(
                            value = searchText,
                            onValueChange = { searchText = it },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            label = { Text("Cari foto atau video") },
                            singleLine = true
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${visibleMedia.size} item")
                        if (!isSelectionMode) {
                            TextButton(onClick = { newestFirst = !newestFirst }) {
                                Text(if (newestFirst) "Terbaru ↓" else "Terlama ↑")
                            }
                        } else {
                            Text("Tap foto untuk memilih", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (visibleMedia.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Tidak ada media yang cocok")
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 112.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(4.dp)
                        ) {
                            itemsIndexed(
                       press("UNCHECKED_CAST")
            return GalleryViewModel(context) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GalleryScreen(
    media: List<GalleryMedia>,
    hasPermission: Boolean,
    isLoading: Boolean,
    clearSelectionKey: Int,
    onRequestPermission: () -> Unit,
    onShare: (GalleryMedia) -> Unit,
    onShareMultiple: (List<GalleryMedia>) -> Unit,
    onDelete: (GalleryMedia) -> Unit,
    onDeleteMultiple: (List<GalleryMedia>) -> Unit,
    onSetWallpaper: (GalleryMedia) -> Unit
) {
    var currentTab by remember { mutableStateOf(0) }
    var selectedAlbum by remember { mutableStateOf<String?>(null) }
    var searchText by remember { mutableStateOf("") }
    var newestFirst by remember { mutableStateOf(true) }
    var previewMediaIndex by remember { mutableStateOf<Int?>(null) }
    var detailMedia by remember { mutableStateOf<GalleryMedia?>(null) }
    var deleteCandidates by remember { mutableStateOf<List<GalleryMedia>>(emptyList()) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedUris by remember { mutableStateOf<Set<Uri>>(emptySet()) }

    fun exitSelectionMode() {
        isSelectionMode = false
        selectedUris = emptySet()
    }

    fun toggleSelect(uri: Uri) {
        val next = selectedUris.toMutableSet()
        if (next.contains(uri)) next.remove(uri) else next.add(uri)
        selectedUris = next
        if (selectedUris.isEmpty()) {
            isSelectionMode = false
        }
    }

    LaunchedEffect(clearSelectionKey) {
        if (clearSelectionKey > 0) {
            exitSelectionMode()
        }
    }

    val albums = remember(media) {
        media.groupBy { it.album }
            .map { (name, items) -> Album(name, items.first().uri, items.size) }
            .sortedByDescending { it.count }
    }

    val visibleMedia = remember(media, selectedAlbum, searchText, newestFirst) {
        val filtered = media.filter { item ->
            val matchesAlbum = selectedAlbum == null || item.album == selectedAlbum
            val query = searchText.trim().lowercase(Locale.getDefault())
            val matchesSearch = query.isEmpty() || item.name.lowercase(Locale.getDefault()).contains(query)
            matchesAlbum && matchesSearch
        }
        if (newestFirst) filtered.sortedByDescending { it.dateAdded } else filtered.sortedBy { it.dateAdded }
    }

    val selectedMediaList = remember(visibleMedia, selectedUris) {
        visibleMedia.filter { selectedUris.contains(it.uri) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (isSelectionMode) {
                        Text("${selectedUris.size} dipilih")
                    } else {
                        Text(
                            if (selectedAlbum != null) selectedAlbum!!
                            else if (currentTab == 0) "Semua Foto"
                            else "Album"
                        )
                    }
                },
                actions = {
                    if (currentTab == 0 && visibleMedia.isNotEmpty()) {
                        if (isSelectionMode) {
                            TextButton(
                                onClick = {
                                    if (selectedUris.size == visibleMedia.size) {
                                        exitSelectionMode()
                                    } else {
                                        selectedUris = visibleMedia.map { it.uri }.toSet()
                                    }
                                }
                            ) {
                                Text(if (selectedUris.size == visibleMedia.size) "Batal semua" else "Pilih semua")
                            }
                            TextButton(onClick = { exitSelectionMode() }) {
                                Text("Batal")
                            }
                        } else {
                            TextButton(onClick = { isSelectionMode = true }) {
                                Text("Pilih")
                            }
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (isSelectionMode) {
                Surface(
                    tonalElevation = 3.dp,
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { onShareMultiple(selectedMediaList) },
                            enabled = selectedMediaList.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Bagikan (${selectedMediaList.size})")
                        }
                        Button(
                            onClick = { deleteCandidates = selectedMediaList },
                            enabled = selectedMediaList.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Hapus (${selectedMediaList.size})")
                        }
                    }
                }
            } else {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentTab == 0,
                        onClick = { currentTab = 0 },
                        icon = { Icon(Icons.Default.Home, contentDescription = "Foto") },
                        label = { Text("Foto") }
                    )
                    NavigationBarItem(
                        selected = currentTab == 1,
                        onClick = {
                            exitSelectionMode()
                            currentTab = 1
                            selectedAlbum = null
                        },
                        icon = { Icon(Icons.Default.List, contentDescription = "Album") },
                        label = { Text("Album") }
                    )
                }
            }
        }
    ) { padding ->
              if (!hasPermission) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Izin akses foto dan video dibutuhkan untuk menampilkan galeri.")
                Spacer(Modifier.height(12.dp))
                Button(onClick = onRequestPermission) { Text("Izinkan akses") }
            }
        } else if (isLoading) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Memuat galeri...", style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                if (currentTab == 0) {
                    if (selectedAlbum != null && !isSelectionMode) {
                        TextButton(
                            onClick = { selectedAlbum = null },
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            Text("< Kembali ke Album")
                        }
                    }
                    if (!isSelectionMode) {
                        OutlinedTextField(
                            value = searchText,
                            onValueChange = { searchText = it },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            label = { Text("Cari foto atau video") },
                            singleLine = true
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${visibleMedia.size} item")
                        if (!isSelectionMode) {
                            TextButton(onClick = { newestFirst = !newestFirst }) {
                                Text(if (newestFirst) "Terbaru ↓" else "Terlama ↑")
                            }
                        } else {
                            Text("Tap foto untuk memilih", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (visibleMedia.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Tidak ada media yang cocok")
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 112.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(4.dp)
                        ) {
                            itemsIndexed(
                                items = visibleMedia,
                                key = { _, item -> item.uri.toString() }
                            ) { index, item ->
                                val isSelected = selectedUris.contains(item.uri)
                                MediaThumbnail(
                                    media = item,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = isSelected,
                                    onClick = {
                                        if (isSelectionMode) {
                                            toggleSelect(item.uri)
                                        } else {
                                            previewMediaIndex = index
                                        }
                                    },
                                    onLongClick = {
                                        if (!isSelectionMode) {
                                            isSelectionMode = true
                                            selectedUris = setOf(item.uri)
                                        } else {
                                            toggleSelect(item.uri)
                                        }
                                    }
                                )
                            }
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 120.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(items = albums, key = { it.name }) { album ->
                            AlbumThumbnail(album = album, onClick = {
                                selectedAlbum = album.name
                                currentTab = 0
                            })
                        }
                    }
                }
            }
        }
    }

    detailMedia?.let { item ->
        MediaDetailBottomSheet(
            media = item,
            onDismiss = { detailMedia = null }
        )
    }

    previewMediaIndex?.let { index ->
        MediaPreviewDialog(
            mediaList = visibleMedia,
            initialIndex = index,
            onDismiss = { previewMediaIndex = null },
            onShowDetail = { detailMedia = it },
            onShare = { onShare(it) },
            onDelete = { deleteCandidates = listOf(it) },
            onSetWallpaper = { onSetWallpaper(it) }
        )
    }

    if (deleteCandidates.isNotEmpty()) {
        val count = deleteCandidates.size
        val dialogMessage = if (count == 1) {
            "Hapus \"${deleteCandidates.first().name}\"? Android mungkin akan meminta konfirmasi sebelum file dihapus."
        } else {
            "Hapus $count media terpilih? Android mungkin akan meminta konfirmasi sebelum file dihapus."
        }
        AlertDialog(
            onDismissRequest = { deleteCandidates = emptyList() },
            title = { Text(if (count == 1) "Hapus media?" else "Hapus $count media?") },
            text = { Text(dialogMessage) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toDelete = deleteCandidates
                        deleteCandidates = emptyList()
                        previewMediaIndex = null
                        if (toDelete.size == 1) {
                            onDelete(toDelete.first())
                        } else {
                            onDeleteMultiple(toDelete)
                        }
                    }
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidates = emptyList() }) { Text("Batal") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaDetailBottomSheet(
    media: GalleryMedia,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val formattedSize = remember(media.sizeBytes) {
        if (media.sizeBytes > 0L) Formatter.formatFileSize(context, media.sizeBytes) else "-"
    }
    val formattedDate = remember(media.dateAdded) {
        if (media.dateAdded > 0L) {
            DateFormat.format("dd MMM yyyy, HH:mm", Date(media.dateAdded * 1000L)).toString()
        } else {
            "-"
        }
    }
    val resolutionText = if (media.width > 0 && media.height > 0) {
        "${media.width} x ${media.height} px"
    } else {
        "-"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = media.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (media.isVideo) "Tipe: Video" else "Tipe: Foto",
                style = MaterialTheme.typography.bodyMedium
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            DetailRow(label = "Album", value = media.album)
            DetailRow(label = "Folder", value = media.relativePath)
            DetailRow(label = "Resolusi", value = resolutionText)
            DetailRow(label = "Ukuran", value = formattedSize)
            DetailRow(label = "Tanggal", value = formattedDate)
            DetailRow(label = "Format", value = media.mimeType.ifBlank { "-" })
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun AlbumThumbnail(album: Album, onClick: () -> Unit) {
    Column(modifier = Modifier.clickable(onClick = onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(album.coverUri)
                    .crossfade(true)
                    .build(),
                contentDescription = album.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(text = album.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
        Text(text = "${album.count} item", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaThumbnail(
    media: GalleryMedia,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .padding(2.dp)
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(4.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(media.uri)
                .crossfade(true)
                .build(),
            contentDescription = media.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .graphicsLayer(
                    scaleX = if (isSelected) 0.92f else 1f,
                    scaleY = if (isSelected) 0.92f else 1f
                )
        )
        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
            )
        }
        if (isSelectionMode) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp),
                shape = CircleShape,
                color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.45f),
                border = BorderStroke(1.5.dp, Color.White)
            ) {
                if (isSelected) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Terpilih",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
        Box(modifier = Modifier.fillMaxSize().padding(6.dp)) {
            Text(
                text = if (media.isVideo) "▶" else "",
                modifier = Modifier.align(Alignment.BottomEnd),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaPreviewDialog(
    mediaList: List<GalleryMedia>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    onShowDetail: (GalleryMedia) -> Unit,
    onShare: (GalleryMedia) -> Unit,
    onDelete: (GalleryMedia) -> Unit,
    onSetWallpaper: (GalleryMedia) -> Unit
) {
    var showInfo by remember { mutableStateOf(false) }
    val pagerState = rememberPagerState(
        initialPage = initialIndex,
        pageCount = { mediaList.size }
    )
    var currentPageScale by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(pagerState.currentPage) {
        currentPageScale = 1f
    }

    val currentMedia = mediaList.getOrNull(pagerState.currentPage)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = currentPageScale <= 1f
            ) { page ->
                val item = mediaList[page]
                if (item.isVideo) {
                    VideoPlayerView(media = item)
                } else {
                    ZoomableImage(
                        media = item,
                        onScaleChanged = { newScale ->
                            if (page == pagerState.currentPage) {
                                currentPageScale = newScale
                            }
                        }
                    )
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(top = 12.dp, start = 8.dp, end = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Tutup", color = Color.White)
                }
                Text(
                    text = if (mediaList.isNotEmpty()) "${pagerState.currentPage + 1} / ${mediaList.size}" else "",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
                TextButton(onClick = { showInfo = !showInfo }) {
                    Text(if (showInfo) "Sembunyikan" else "Info", color = Color.White)
                }
            }

            AnimatedVisibility(
                visible = showInfo && currentMedia != null,
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                currentMedia?.let { item ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 56.dp, start = 12.dp, end = 12.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Black.copy(alpha = 0.75f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(item.name, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2)
                            Spacer(Modifier.height(4.dp))
                            Text("Album: ${item.album}", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                            Text(
                                text = if (item.isVideo) "Video • ${item.mimeType}" else "Foto • ${item.mimeType}",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            currentMedia?.let { item ->
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    TextButton(onClick = { onShowDetail(item) }) {
                        Text("Detail", color = Color.White)
                    }
                    TextButton(onClick = { onShare(item) }) {
                        Text("Bagikan", color = Color.White)
                    }
                    if (!item.isVideo) {
                        TextButton(onClick = { onSetWallpaper(item) }) {
                            Text("Wallpaper", color = Color.White)
                        }
                    }
                    TextButton(onClick = { onDelete(item) }) {
                        Text("Hapus", color = Color(0xFFFF6B6B))
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImage(
    media: GalleryMedia,
    onScaleChanged: (Float) -> Unit
) {
    var scale by remember(media.uri) { mutableFloatStateOf(1f) }
    var offset by remember(media.uri) { mutableStateOf(Offset.Zero) }

    val state = rememberTransformableState { zoomChange, offsetChange, _ ->
        val newScale = (scale * zoomChange).coerceIn(1f, 5f)

        scale = newScale
        offset = if (newScale > 1f) {
            offset + offsetChange
        } else {
            Offset.Zero
        }

        onScaleChanged(newScale)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .transformable(
                state = state,
                canPan = { scale > 1f }
            )
            .pointerInput(media.uri) {
                detectTapGestures(
                    onDoubleTap = {
                        scale = if (scale > 1f) 1f else 2.5f
                        offset = Offset.Zero
                        onScaleChanged(scale)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(media.uri)
                .crossfade(true)
                .build(),
            contentDescription = media.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y,
                    transformOrigin = TransformOrigin.Center
                )
        )
    }
}

@Composable
private fun VideoPlayerView(media: GalleryMedia) {
    val context = LocalContext.current
    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(PlayerMediaItem.fromUri(media.uri))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            exoPlayer.release()
        }
    }
    AndroidView(
        factory = {
            PlayerView(it).apply {
                player = exoPlayer
                useController = true
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}

class GalleryViewModel(private val context: android.content.Context) : androidx.lifecycle.ViewModel() {
    private val _mediaItems = kotlinx.coroutines.flow.MutableStateFlow<List<GalleryMedia>>(emptyList())
    val mediaItems: kotlinx.coroutines.flow.StateFlow<List<GalleryMedia>> = _mediaItems

    private val _isLoading = kotlinx.coroutines.flow.MutableStateFlow(true)
    val isLoading: kotlinx.coroutines.flow.StateFlow<Boolean> = _isLoading

    init {
        refreshMedia()
    }

    fun refreshMedia() {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                _mediaItems.value = loadMedia()
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isLoading.value = false
            }
        }
    }

    private fun loadMedia(): List<GalleryMedia> {
        val result = mutableListOf<GalleryMedia>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.BUCKET_DISPLAY_NAME,
            MediaStore.Files.FileColumns.RELATIVE_PATH,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.DATE_ADDED,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.WIDTH,
            MediaStore.Files.FileColumns.HEIGHT,
            MediaStore.Files.FileColumns.MEDIA_TYPE
        )
        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)"
        val selectionArgs = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
        )
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_ADDED} DESC"
        context.contentResolver.query(
            collection,
            projection,
            selection,
            selectionArgs,
            sortOrder
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val bucketColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.BUCKET_DISPLAY_NAME)
            val relativeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.RELATIVE_PATH)
            val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
            val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_ADDED)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val widthColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.WIDTH)
            val heightColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.HEIGHT)
            val typeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val mediaType = cursor.getInt(typeColumn)
                val isVideo = mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                val contentUri = if (isVideo) {
                    ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                } else {
                    ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                }
                val albumName = cursor.getString(bucketColumn) ?: "Lainnya"
                result.add(
                    GalleryMedia(
                        uri = contentUri,
                        name = cursor.getString(nameColumn) ?: "Tanpa nama",
                        album = albumName,
                        relativePath = cursor.getString(relativeColumn) ?: "",
                        mimeType = cursor.getString(mimeColumn) ?: "",
                        dateAdded = cursor.getLong(dateColumn),
                        sizeBytes = cursor.getLong(sizeColumn),
                        width = cursor.getInt(widthColumn),
                        height = cursor.getInt(heightColumn),
                        isVideo = isVideo
                    )
                )
            }
        }
        return result
    }

}
