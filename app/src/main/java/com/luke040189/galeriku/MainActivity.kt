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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.luke040189.galeriku.ui.theme.GalerikuTheme
import java.util.Locale

data class GalleryMedia(
    val uri: Uri,
    val name: String,
    val album: String,
    val mimeType: String,
    val dateAdded: Long,
    val isVideo: Boolean
)

class MainActivity : ComponentActivity() {

    private val mediaItems = mutableStateOf<List<GalleryMedia>>(emptyList())
    private val hasMediaPermission = mutableStateOf(false)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            updatePermissionState()
            if (hasMediaPermission.value) {
                mediaItems.value = loadMedia()
            }
        }

    private val deleteConfirmationLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            mediaItems.value = loadMedia()
        }

    private val legacyDeleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            mediaItems.value = loadMedia()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        updatePermissionState()
        if (hasMediaPermission.value) {
            mediaItems.value = loadMedia()
        }

        setContent {
            GalerikuTheme {
                GalleryScreen(
                    media = mediaItems.value,
                    hasPermission = hasMediaPermission.value,
                    onRequestPermission = ::requestMediaPermission,
                    onShare = ::shareMedia,
                    onDelete = ::requestDelete
                )
            }
        }

        if (!hasMediaPermission.value) {
            requestMediaPermission()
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
            ContextCompat.checkSelfPermission(this, permission) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    private fun loadMedia(): List<GalleryMedia> {
        val result = mutableListOf<GalleryMedia>()

        result += queryMedia(
            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            isVideo = false
        )
        result += queryMedia(
            collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            isVideo = true
        )

        return result.sortedByDescending { it.dateAdded }
    }

    private fun queryMedia(
        collection: Uri,
        isVideo: Boolean
    ): List<GalleryMedia> {
        val result = mutableListOf<GalleryMedia>()

        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.MIME_TYPE,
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
                val idColumn =
                    cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameColumn =
                    cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val dateColumn =
                    cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val mimeColumn =
                    cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val albumColumn =
                    cursor.getColumnIndex(MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val name = if (nameColumn >= 0) {
                        cursor.getString(nameColumn).orEmpty()
                    } else {
                        "Media"
                    }
                    val dateAdded = if (dateColumn >= 0) {
                        cursor.getLong(dateColumn)
                    } else {
                        0L
                    }
                    val mimeType = if (mimeColumn >= 0) {
                        cursor.getString(mimeColumn).orEmpty()
                    } else if (isVideo) {
                        "video/*"
                    } else {
                        "image/*"
                    }
                    val album = if (albumColumn >= 0) {
                        cursor.getString(albumColumn).orEmpty()
                    } else {
                        ""
                    }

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
        } catch (_: SecurityException) {
            // Bisa terjadi jika izin untuk jenis media ini tidak diberikan.
        } catch (_: IllegalArgumentException) {
            // Abaikan kolom yang tidak tersedia pada perangkat tertentu.
        }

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
                val pendingIntent: PendingIntent =
                    MediaStore.createDeleteRequest(contentResolver, listOf(media.uri))

                deleteConfirmationLauncher.launch(
                    IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                )
            } else {
                val intent = Intent(Intent.ACTION_DELETE).apply {
                    data = media.uri
                }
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
    onRequestPermission: () -> Unit,
    onShare: (GalleryMedia) -> Unit,
    onDelete: (GalleryMedia) -> Unit
) {
    var searchText by remember { mutableStateOf("") }
    var selectedAlbum by remember { mutableStateOf("Semua") }
    var newestFirst by remember { mutableStateOf(true) }
    var previewMedia by remember { mutableStateOf<GalleryMedia?>(null) }
    var deleteCandidate by remember { mutableStateOf<GalleryMedia?>(null) }

    val albums = remember(media) {
        media.map { it.album }.distinct().sorted()
    }

    val visibleMedia = remember(media, searchText, selectedAlbum, newestFirst) {
        val filtered = media.filter { item ->
            val matchesAlbum = selectedAlbum == "Semua" || item.album == selectedAlbum
            val query = searchText.trim().lowercase(Locale.getDefault())
            val matchesSearch = query.isEmpty() ||
                item.name.lowercase(Locale.getDefault()).contains(query) ||
                item.album.lowercase(Locale.getDefault()).contains(query)

            matchesAlbum && matchesSearch
        }

        if (newestFirst) {
            filtered.sortedByDescending { it.dateAdded }
        } else {
            filtered.sortedBy { it.dateAdded }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("GALERI-KU") })
        }
    ) { padding ->
        if (!hasPermission) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Izin akses foto dan video dibutuhkan untuk menampilkan galeri.")
                Spacer(Modifier.height(12.dp))
                Button(onClick = onRequestPermission) {
                    Text("Izinkan akses")
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    label = { Text("Cari foto, video, atau album") },
                    singleLine = true
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${visibleMedia.size} item")
                    TextButton(onClick = { newestFirst = !newestFirst }) {
                        Text(if (newestFirst) "Terbaru ↓" else "Terlama ↑")
                    }
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val albumOptions = listOf("Semua") + albums
                    items(albumOptions) { album ->
                        FilterChip(
                            selected = selectedAlbum == album,
                            onClick = { selectedAlbum = album },
                            label = { Text(album) }
                        )
                    }
                }

                if (visibleMedia.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (media.isEmpty()) "Belum ada foto atau video"
                            else "Tidak ada media yang cocok"
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 112.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(4.dp)
                    ) {
                        items(
                            items = visibleMedia,
                            key = { it.uri.toString() }
                        ) { item ->
                            MediaThumbnail(
                                media = item,
                                onClick = { previewMedia = item }
                            )
                        }
                    }
                }
            }
        }
    }

    previewMedia?.let { item ->
        MediaPreviewDialog(
            media = item,
            onDismiss = { previewMedia = null },
            onShare = { onShare(item) },
            onDelete = { deleteCandidate = item }
        )
    }

    deleteCandidate?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Hapus media?") },
            text = { Text("Android mungkin akan meminta konfirmasi sebelum file dihapus.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteCandidate = null
                        previewMedia = null
                        onDelete(item)
                    }
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun MediaThumbnail(
    media: GalleryMedia,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .padding(2.dp)
            .fillMaxWidth()
            .aspectRatio(1f)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = media.uri,
            contentDescription = media.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp)
        ) {
            Text(
                text = if (media.isVideo) "▶" else "",
                modifier = Modifier.align(Alignment.BottomEnd),
                color = MaterialTheme.colorScheme.onPrimary,
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}

@Composable
private fun MediaPreviewDialog(
    media: GalleryMedia,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false) // FULL SCREEN FIX
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = media.name,
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                        maxLines = 1
                    )
                    TextButton(onClick = onDismiss) { 
                        Text("Tutup", color = Color.White) 
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f) // Biar ngisi sisa ruang di tengah
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    if (media.isVideo) {
                        VideoPlayer(
                            uri = media.uri,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        AsyncImage(
                            model = media.uri,
                            contentDescription = media.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onShare) { 
                        Text("Bagikan", color = Color.White) 
                    }
                    TextButton(onClick = onDelete) { 
                        Text("Hapus", color = Color.White) 
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPlayer(
    uri: Uri,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(PlayerMediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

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