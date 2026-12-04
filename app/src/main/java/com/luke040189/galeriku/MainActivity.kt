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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.luke040189.galeriku.ui.theme.GalerikuTheme
import java.util.Date
import java.util.Locale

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

    private val mediaItems = mutableStateOf<List<GalleryMedia>>(emptyList())
    private val hasMediaPermission = mutableStateOf(false)
    private val isLoading = mutableStateOf(true)
    private val clearSelectionTrigger = mutableStateOf(0)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            updatePermissionState()
            if (hasMediaPermission.value) {
                loadMediaAsync()
            } else {
                isLoading.value = false
            }
        }

    private val deleteConfirmationLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                clearSelectionTrigger.value += 1
                loadMediaAsync()
            }
        }

    private val legacyDeleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                clearSelectionTrigger.value += 1
                loadMediaAsync()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        updatePermissionState()
        if (hasMediaPermission.value) {
            loadMediaAsync()
        } else {
            requestMediaPermission()
        }

        setContent {
            GalerikuTheme {
                GalleryScreen(
                    media = mediaItems.value,
                    hasPermission = hasMediaPermission.value,
                    isLoading = isLoading.value,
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

    private fun loadMediaAsync() {
        isLoading.value = true
        Thread {
            val loaded = loadMedia()
            runOnUiThread {
                mediaItems.value = loaded
                isLoading.value = false
            }
        }.start()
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

    private fun loadMedia(): List<GalleryMedia> {
        val result = mutableListOf<GalleryMedia>()
        result += queryMedia(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false)
        result += queryMedia(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
        return result.sortedByDescending { it.dateAdded }
    }

    private fun queryMedia(collection: Uri, isVideo: Boolean): List<GalleryMedia> {
        val result = mutableListOf<GalleryMedia>()
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME
        )

        try {
            contentResolver.query(
                collection,
                projection,
                null,
                null,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val dateColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val mimeColumn = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val sizeColumn = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val widthColumn = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
                val heightColumn = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
                val relPathColumn = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                val albumColumn = cursor.getColumnIndex(MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val name = if (nameColumn >= 0) cursor.getString(nameColumn).orEmpty() else "Media"
                    val dateAdded = if (dateColumn >= 0) cursor.getLong(dateColumn) else 0L
                    val mimeType = if (mimeColumn >= 0) {
                        cursor.getString(mimeColumn).orEmpty()
                    } else if (isVideo) {
                        "video/*"
                    } else {
                        "image/*"
                    }
                    val sizeBytes = if (sizeColumn >= 0) cursor.getLong(sizeColumn) else 0L
                    val width = if (widthColumn >= 0) cursor.getInt(widthColumn) else 0
                    val height = if (heightColumn >= 0) cursor.getInt(heightColumn) else 0
                    val relPath = if (relPathColumn >= 0) cursor.getString(relPathColumn).orEmpty() else ""
                    val album = if (albumColumn >= 0) cursor.getString(albumColumn).orEmpty() else ""

                    result += GalleryMedia(
                        uri = ContentUris.withAppendedId(collection, id),
                        name = name.ifBlank { "Media" },
                        album = album.ifBlank { "Lainnya" },
                        relativePath = relPath.ifBlank { "-" },
                        mimeType = mimeType,
                        dateAdded = dateAdded,
                        sizeBytes = sizeBytes,
                        width = width,
                        height = height,
                        isVideo = isVideo
                    )
                }
            }
        } catch (_: Exception) { }

        return result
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
                                Text(
                                    if (selectedUris.size == visibleMedia.size) "Batal semua" else "Pilih semua"
                                )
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
                CircularProgressIndicator()
                Spacer(modifier = Modifier.height(16.dp))
                Text("Memuat galeri...", modifier = Modifier.padding(top = 48.dp))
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
        Text(text = "${album.count} item", fontSize = 12.sp, color = Color.Gray)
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
    val pagerState = rememberPagerState(initialPage = initialIndex) { mediaList.size }
    var isImmersive by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            Column(modifier = Modifier.fillMaxSize()) {

                val currentMedia = mediaList[pagerState.currentPage]

                AnimatedVisibility(visible = !isImmersive) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.75f))
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = currentMedia.name,
                            color = Color.White,
                            modifier = Modifier.weight(1f),
                            maxLines = 1
                        )
                        TextButton(onClick = onDismiss) { Text("Tutup", color = Color.White) }
                    }
                }

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) { page ->
                    val media = mediaList[page]
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(onTap = { isImmersive = !isImmersive })
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (media.isVideo) {
                            VideoPlayer(uri = media.uri, modifier = Modifier.fillMaxWidth())
                        } else {
                            ZoomableImage(uri = media.uri, contentDescription = media.name)
                        }
                    }
                }

                AnimatedVisibility(visible = !isImmersive) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.85f))
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { onShowDetail(currentMedia) }) {
                            Text("Detail", color = Color.White)
                        }
                        if (!currentMedia.isVideo) {
                            TextButton(onClick = { onSetWallpaper(currentMedia) }) {
                                Text("Set Wallpaper", color = Color.White)
                            }
                        }
                        TextButton(onClick = { onShare(currentMedia) }) {
                            Text("Bagikan", color = Color.White)
                        }
                        TextButton(onClick = { onDelete(currentMedia) }) {
                            Text("Hapus", color = Color.Red)
                        }
                    }
                }
            }
        }
    }
}

// PINCH TO ZOOM (TANPA DOUBLE TAP & AMAN SAAT SCALE <= 1F)
@Composable
fun ZoomableImage(uri: Uri, contentDescription: String) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    val state = rememberTransformableState { zoomChange, offsetChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
        scale = nextScale
        offset = if (nextScale > 1f) offset + offsetChange else Offset.Zero
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(uri)
                .crossfade(true)
                .build(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
                // KUNCI ANTI KONFLIK: Transformable cuma aktif kalau lagi di-zoom
                .then(
                    if (scale > 1f) {
                        Modifier.transformable(state = state)
                    } else {
                        Modifier
                    }
                )
        )
    }
}

@Composable
private fun VideoPlayer(uri: Uri, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(PlayerMediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            PlayerView(viewContext).apply {
                this.player = player
                useController = true
            }
        },
        update = { it.player = player }
    )
}
