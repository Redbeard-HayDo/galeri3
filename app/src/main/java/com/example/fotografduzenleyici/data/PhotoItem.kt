package com.example.fotografduzenleyici.data

import android.net.Uri

data class PhotoItem(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val dateAddedSeconds: Long,
    /** Klasör yolu (ör. "Pictures/Screenshots/"). Android 9 ve altında dosyanın tam yolu. */
    val relativePath: String = "",
    val width: Int = 0,
    val height: Int = 0,
)
