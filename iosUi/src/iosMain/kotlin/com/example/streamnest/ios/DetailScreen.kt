package com.example.streamnest.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.streamnest.Meta
import com.example.streamnest.StreamItem
import com.example.streamnest.Video
import kotlinx.coroutines.launch

private val Accent = Color(0xFFE50914)

private fun seasons(videos: List<Video>?): List<Int> {
    val s = videos?.mapNotNull { it.season }?.distinct().orEmpty()
    return s.filter { it > 0 }.sorted() + s.filter { it == 0 }
}

private fun episodeTitle(v: Video) = v.title ?: v.name ?: ""

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    state: AppState,
    meta: Meta,
    /** The stream, the video id it plays (episode id for series) and a label like "S1 E3". */
    onPlay: (StreamItem, String, String) -> Unit,
    onBack: () -> Unit
) {
    var full by remember { mutableStateOf(meta) }
    var loadingMeta by remember { mutableStateOf(true) }
    var selectedSeason by remember { mutableStateOf<Int?>(null) }
    var streams by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var streamsLoading by remember { mutableStateOf(false) }
    var streamsLoaded by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val addon = remember(meta.type, meta.id) { state.metaAddon(meta.type, meta.id) }

    LaunchedEffect(addon) {
        val loaded = addon?.let { state.client.meta(it, meta.type, meta.id) }
        full = loaded ?: meta
        if (full.type == "series" && selectedSeason == null) {
            selectedSeason = seasons(full.videos).firstOrNull()
        }
        loadingMeta = false
    }

    var video by remember { mutableStateOf(meta.id to "") }
    fun loadStreams(id: String, label: String = "") {
        video = id to label
        streamsLoading = true
        streamsLoaded = false
        scope.launch {
            streams = StreamQuality.sort(state.client.streams(state.addons.value, meta.type, id))
            streamsLoading = false
            streamsLoaded = true
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            ) {
                Poster(url = full.background ?: full.poster, modifier = Modifier.fillMaxSize())
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }
            }

            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text(
                    full.name,
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                val bits = listOfNotNull(full.releaseInfo, full.runtime, full.imdbRating)
                    .filter { it.isNotBlank() }
                if (bits.isNotEmpty()) {
                    Text(
                        bits.joinToString(" · "),
                        color = Color.Gray,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                full.genres?.takeIf { it.isNotEmpty() }?.let {
                    Text(
                        it.joinToString(", "),
                        color = Color.Gray,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                full.description?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        color = Color.Gray,
                        fontSize = 14.sp,
                        maxLines = if (expanded) Int.MAX_VALUE else 6,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .clickable { expanded = !expanded }
                    )
                }
            }
        }

        item { Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { MyListButton(full) } }

        if (full.type == "series" && seasons(full.videos).isNotEmpty()) {
            item {
                LazyRow(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(seasons(full.videos)) { s ->
                        FilterChip(
                            selected = selectedSeason == s,
                            onClick = { selectedSeason = s },
                            label = {
                                Text(
                                    if (s == 0) "Specials" else "Season $s",
                                    color = Color.White
                                )
                            }
                        )
                    }
                }
            }

            val episodes = full.videos.orEmpty()
                .filter { it.season == selectedSeason }
                .sortedBy { it.episode ?: 0 }

            items(episodes) { ep ->
                Text(
                    "E${ep.episode ?: 0} · ${episodeTitle(ep)}",
                    color = Color.White,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { loadStreams(ep.id, "S${ep.season ?: 0} E${ep.episode ?: 0}") }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        } else if (full.type != "series") {
            item {
                Button(
                    onClick = { loadStreams(meta.id) },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Text("Find sources", color = Color.White)
                }
            }
        }

        if (loadingMeta || streamsLoading) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp)
                        .wrapContentSize(Alignment.Center)
                ) {
                    CircularProgressIndicator(color = Accent)
                }
            }
        } else if (streamsLoaded && streams.isEmpty()) {
            item {
                Text(
                    "No sources found",
                    color = Color.Gray,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp)
                        .wrapContentSize(Alignment.Center)
                )
            }
        }

        items(streams) { item ->
            StreamRow(item, onClick = { onPlay(item, video.first, video.second) })
        }
    }
}

@Composable
private fun StreamRow(item: StreamItem, onClick: () -> Unit) {
    val info = item.stream
    val quality = StreamQuality.label(item)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (quality.isNotEmpty()) {
            Text(
                quality,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Accent)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            info.name?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            info.title?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color.Gray, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(item.addonName, color = Color.Gray, fontSize = 12.sp)
    }
}
