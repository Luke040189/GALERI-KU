package com.luke040189.galeriku

import android.Manifest
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import java.util.Locale
import kotlinx.coroutines.delay

data class GalleryMedia(
    val uri: Uri,
    val name: String,
    val album: String,
    val mimeType: String,
    val dateAdded: Long,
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
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            loadMediaAsync()
        }

    private val legacyDeleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            loadMediaAsync()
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
                    onRequestPermission = ::requestMediaPermission,
                    onShare = ::shareMedia,
                    onDelete = ::requestDelete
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
            MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME
        )

        try {
            contentResolver.query(collection, projection, null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val dateColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val mimeColumn = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val albumColumn = cursor.getColumnIndex(MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val name = if (nameColumn >= 0) cursor.getString(nameColumn).orEmpty() else "Media"
                    val dateAdded = if (dateColumn >= 0) cursor.getLong(dateColumn) else 0L
                    val mimeType = if (mimeColumn >= 0) cursor.getString(mimeColumn).orEmpty() else if (isVideo) "video/*" else "image/*"
                    val album = if (albumColumn >= 0) cursor.getString(albumColumn).orEmpty() else ""

                    result += GalleryMedia(
                        uri = ContentUris.withAppendedId(collection, id),
                        name = name,
                        album = album.ifBlank { "Lainnya" },
                        mimeType = mimeType,
                        dateAdded = dateAdded,
                        isVideo = isVideo
                    )
                }
            }
        } catch (_: Exception) { }

        return result
    }

    private fun shareMedia(media: GalleryMedia) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = media.mimeType
            putExtra(Intent.EXTRA_STREAM, media.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Bagikan media"))
    }

    private fun requestDelete(media: GalleryMedia) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val pendingIntent: PendingIntent = MediaStore.createDeleteRequest(contentResolver, listOf(media.uri))
                deleteConfirmationLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
            } else {
                val intent = Intent(Intent.ACTION_DELETE).apply { data = media.uri }
                legacyDeleteLauncher.launch(intent)
            }
        } catch (exception: Exception) {
            Toast.makeText(this, "Tidak bisa menghapus media: ${exception.localizedMessage ?: "coba lagi"}", Toast.LENGTH_LONG).show()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GalleryScreen(
    media: List<GalleryMedia>,
    hasPermission: Boolean,
    isLoading: Boolean,
    onRequestPermission: () -> Unit,
    onShare: (GalleryMedia) -> Unit,
    onDelete: (GalleryMedia) -> Unit
) {
    var currentTab by remember { mutableStateOf(0) }
    var selectedAlbum by remember { mutableStateOf<String?>(null) }
    var searchText by remember { mutableStateOf("") }
    var newestFirst by remember { mutableStateOf(true) }
    var previewMediaIndex by remember { mutableStateOf<Int?>(null) }
    var deleteCandidate by remember { mutableStateOf<GalleryMedia?>(null) }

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

    Scaffold(
        topBar = {
            TopAppBar(title = { 
                Text(if (selectedAlbum != null) selectedAlbum!! else if (currentTab == 0) "Semua Foto" else "Album") 
            })
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentTab == 0,
                    onClick = { currentTab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Foto") },
                    label = { Text("Foto") }
                )
                NavigationBarItem(
                    selected = currentTab == 1,
                    onClick = { currentTab = 1; selectedAlbum = null },
                    icon = { Icon(Icons.Default.List, contentDescription = "Album") },
                    label = { Text("Album") }
                )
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
                    if (selectedAlbum != null) {
                        TextButton(onClick = { selectedAlbum = null }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text("< Kembali ke Album")
                        }
                    }
                    
                    OutlinedTextField(
                        value = searchText,
                        onValueChange = { searchText = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        label = { Text("Cari foto atau video") },
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${visibleMedia.size} item")
                        TextButton(onClick = { newestFirst = !newestFirst }) {
                            Text(if (newestFirst) "Terbaru ↓" else "Terlama ↑")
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
                                MediaThumbnail(
                                    media = item, 
                                    onClick = { previewMediaIndex = index }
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

    previewMediaIndex?.let { index ->
        MediaPreviewDialog(
            mediaList = visibleMedia,
            initialIndex = index,
            onDismiss = { previewMediaIndex = null },
            onShare = { onShare(it) },
            onDelete = { deleteCandidate = it }
        )
    }

    deleteCandidate?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Hapus media?") },
            text = { Text("Android mungkin akan meminta konfirmasi sebelum file dihapus.") },
            confirmButton = {
                TextButton(onClick = { deleteCandidate = null; previewMediaIndex = null; onDelete(item) }) { Text("Hapus") }
            },
            dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("Batal") } }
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

@Composable
private fun MediaThumbnail(media: GalleryMedia, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(2.dp)
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(4.dp)) // Sudut melengkung modern
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(media.uri)
                .crossfade(true)
                .build(),
            contentDescription = media.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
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
    onShare: (GalleryMedia) -> Unit,
    onDelete: (GalleryMedia) -> Unit
) {
    val pagerState = rememberPagerState(initialPage = initialIndex) { mediaList.size }
    var isImmersive by remember { mutableStateOf(false) } // State buat nyembunyiin UI

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            Column(modifier = Modifier.fillMaxSize()) {
                
                val currentMedia = mediaList[pagerState.currentPage]
                
                // Header (Sembunyi kalau immersive)
                AnimatedVisibility(visible = !isImmersive) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp), 
                        horizontalArrangement = Arrangement.SpaceBetween, 
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = currentMedia.name, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1)
                        TextButton(onClick = onDismiss) { Text("Tutup", color = Color.White) }
                    }
                }
                
                // Area Pager
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) { page ->
                    val media = mediaList[page]
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(onTap = { isImmersive = !isImmersive }) // Tap buat toggle UI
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
                
                // Footer (Sembunyi kalau immersive)
                AnimatedVisibility(visible = !isImmersive) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp), 
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { onShare(currentMedia) }) { Text("Bagikan", color = Color.White) }
                        TextButton(onClick = { onDelete(currentMedia) }) { Text("Hapus", color = Color.White) }
                    }
                }
            }
        }
    }
}

// FITUR DOUBLE TAP & PINCH TO ZOOM
@Composable
fun ZoomableImage(uri: Uri, contentDescription: String) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    
    val state = rememberTransformableState { zoomChange, offsetChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 5f)
        if (scale > 1f) {
            offset += offsetChange
        } else {
            offset = Offset.Zero
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        // Logika Double Tap
                        scale = if (scale > 1.5f) 1f else 2.5f
                        offset = Offset.Zero
                    }
                )
            }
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
                .transformable(state = state)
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