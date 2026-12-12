package com.example.streamnest.ios

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.streamnest.WatchEntry

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContinueRow(onResume: (WatchEntry) -> Unit) {
    val entries by WatchHistory.entries.collectAsState()
    if (entries.isEmpty()) return

    var expandedEntry by remember { mutableStateOf<WatchEntry?>(null) }

    Column(modifier = Modifier.padding(12.dp)) {
        Text("Continue watching", color = Color.White, fontSize = 16.sp, modifier = Modifier.padding(bottom = 8.dp))

        LazyRow {
            items(entries, key = { it.meta.id }) { entry ->
                Box {
                    Card(
                        modifier = Modifier
                            .width(200.dp)
                            .padding(end = 8.dp)
                            .combinedClickable(onLongClick = { expandedEntry = entry }) { onResume(entry) },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Poster(
                                url = entry.meta.background ?: entry.meta.poster,
                                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))
                            )

                            if (entry.durationMs > 0) {
                                LinearProgressIndicator(
                                    progress = { entry.positionMs.toFloat() / entry.durationMs.toFloat() },
                                    color = Color(0xFFE50914),
                                    trackColor = Color.DarkGray,
                                    modifier = Modifier.padding(top = 8.dp).height(4.dp)
                                )
                            }

                            Text(entry.meta.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))

                            Text(
                                text = entry.label + if (entry.durationMs > 0) " · ${(entry.durationMs - entry.positionMs) / 60000} min left" else "",
                                color = Color.Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }

                    DropdownMenu(expanded = expandedEntry == entry, onDismissRequest = { expandedEntry = null }) {
                        DropdownMenuItem(text = { Text("Remove") }, onClick = { WatchHistory.remove(entry.meta.id); expandedEntry = null })
                    }
                }
            }
        }
    }
}
