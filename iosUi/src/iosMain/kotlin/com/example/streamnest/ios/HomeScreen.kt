package com.example.streamnest.ios

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.streamnest.Addon
import com.example.streamnest.CatalogDef
import com.example.streamnest.Meta

private val Accent = Color(0xFFE50914)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(state: AppState, onOpen: (Meta) -> Unit, onSearch: () -> Unit, onAddons: () -> Unit, onResume: (WatchEntry) -> Unit = {}, onSettings: () -> Unit = onAddons) {
    val addons by state.addons.collectAsState()
    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black,
                    titleContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                title = { Text("Xstream", color = Accent, fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onSearch) { Icon(Icons.Default.Search, "Search") }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Settings") }
                }
            )
        }
    ) { padding ->
        if (addons.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Add an addon to start", color = Color.White, fontSize = 18.sp)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onAddons, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
                        Text("Addons", color = Color.White)
                    }
                }
            }
        } else {
            val rows = remember(addons) {
                state.catalogAddons().flatMap { addon ->
                    addon.manifest.catalogs
                        .filter { it.extra?.any { e -> e.isRequired } != true }
                        .map { addon to it }
                }
            }
            LazyColumn(Modifier.padding(padding)) {
                item(key = "continue") { ContinueRow(onResume) }
                item(key = "mylist") { MyListRow(onOpen) }
                items(rows, key = { "${it.first.baseUrl}|${it.second.type}|${it.second.id}" }) { (addon, catalog) ->
                    CatalogRow(state, addon, catalog, onOpen)
                }
            }
        }
    }
}

@Composable
private fun CatalogRow(state: AppState, addon: Addon, catalog: CatalogDef, onOpen: (Meta) -> Unit) {
    var metas by remember { mutableStateOf<List<Meta>?>(null) }
    LaunchedEffect(addon.baseUrl, catalog.type, catalog.id) {
        metas = try {
            state.client.catalog(addon, catalog.type, catalog.id)
        } catch (_: Exception) {
            emptyList()
        }
    }
    val loaded = metas
    if (loaded == null) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), color = Accent, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(catalog.name ?: catalog.id, color = Color.White, fontSize = 16.sp)
        }
    } else if (loaded.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(catalog.name ?: catalog.id, color = Color.White, fontSize = 16.sp)
                Spacer(Modifier.width(8.dp))
                Text(addon.manifest.name, color = Color.Gray, fontSize = 14.sp)
            }
            Spacer(Modifier.height(8.dp))
            LazyRow {
                items(loaded, key = { it.id }) { meta ->
                    Column(
                        Modifier
                            .width(110.dp)
                            .clickable { onOpen(meta) }
                            .padding(end = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Poster(url = meta.poster, modifier = Modifier.size(110.dp, 165.dp))
                        Spacer(Modifier.height(4.dp))
                        Text(
                            meta.name,
                            color = Color.White,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}
