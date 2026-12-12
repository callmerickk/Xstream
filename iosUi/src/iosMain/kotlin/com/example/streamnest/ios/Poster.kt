package com.example.streamnest.ios

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage

/** One image (poster, backdrop, logo) loaded with Coil 3; a dark box while it loads or when there is none. */
@Composable
fun Poster(url: String?, modifier: Modifier) {
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.background(Color(0xFF1C1C1C)),
    )
}
