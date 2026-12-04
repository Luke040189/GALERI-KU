package com.luke040189.galeriku

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class GalleryViewModel(private val context: Context) : ViewModel() {

    private val _mediaItems = MutableStateFlow<List<GalleryMedia>>(emptyList())
    val mediaItems: StateFlow<List<GalleryMedia>> = _mediaItems.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    init {
        loadMedia()
    }

    fun refreshMedia() {
        loadMedia()
    }

    private fun loadMedia() {
        viewModelScope.launch(Dispatchers.IO) {
            _isLoading.value = true
            val result = mutableListOf<GalleryMedia>()
            result += queryMedia(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false)
            result += queryMedia(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
            
            _mediaItems.value = result.sortedByDescending { it.dateAdded }
            _isLoading.value = false
        }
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
            context.contentResolver.query(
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
}