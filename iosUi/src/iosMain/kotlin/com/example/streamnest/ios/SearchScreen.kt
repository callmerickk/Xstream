package com.example.streamnest.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.streamnest.Meta
import kotlinx.coroutines.*

private val Accent = Color(0xFFE50914)

@Composable
fun SearchScreen(state: AppState, onOpen: (Meta) -> Unit, onBack: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Meta>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    val addons by state.addons.collectAsState()
    val focusRequester = remember { FocusRequester() }
    val trimmed = query.trim()

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    LaunchedEffect(trimmed, addons) {
        if (trimmed.isEmpty()) {
            results = emptyList(); loading = false; return@LaunchedEffect
        }
        loading = true
        delay(400)
        val metas = coroutineScope {
            addons.flatMap { addon ->
                addon.manifest.catalogs
                    .filter { c -> c.extra?.any { it.name == "search" } == true }
                    .map { c -> addon to c }
            }.map { (addon, catalog) ->
                async {
                    try {
                        state.client.search(addon, catalog.type, catalog.id, trimmed)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        emptyList()
                    }
                }
            }.awaitAll()
        }.flatten()
        results = metas.distinctBy { it.id }
        loading = false
    }

    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
                placeholder = { Text("Search", color = Color.Gray) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                    cursorColor = Color.White, focusedBorderColor = Accent, unfocusedBorderColor = Color.Gray
                )
            )
        }
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxSize(), color = Accent, trackColor = Color.Black)
        }
        if (trimmed.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Search movies and series", color = Color.Gray, fontSize = 16.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(results, key = { it.id }) { meta ->
                    Column(Modifier.clickable { onOpen(meta) }) {
                        Poster(
                            url = meta.poster,
                            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp))
                        )
                        Text(
                            text = meta.name, color = Color.White, fontSize = 12.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}
