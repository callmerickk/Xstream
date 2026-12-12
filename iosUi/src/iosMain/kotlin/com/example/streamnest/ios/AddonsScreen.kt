package com.example.streamnest.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.streamnest.Addon
import kotlinx.coroutines.launch

@Composable
fun AddonsScreen(state: AppState, onBack: () -> Unit) {
    val addons by state.addons.collectAsState()
    val scope = rememberCoroutineScope()
    var manifestUrl by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<Addon?>(null) }

    val requestAdd: (String) -> Unit = { url ->
        if (!adding) {
            adding = true
            error = null
            scope.launch {
                try {
                    state.addAddon(url.trim())
                        .onSuccess { manifestUrl = "" }
                        .onFailure { error = it.message ?: "Failed to add addon" }
                } catch (e: Exception) {
                    error = e.message ?: "Failed to add addon"
                } finally {
                    adding = false
                }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(Color.Black).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text("Addons", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = manifestUrl,
                onValueChange = { manifestUrl = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("https://…/manifest.json") },
                singleLine = true
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { requestAdd(manifestUrl) }, enabled = !adding) {
                if (adding) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text("Add")
                }
            }
        }

        error?.let { message ->
            Text(message, color = Color(0xFFE50914), fontSize = 13.sp)
        }

        if (addons.none { it.baseUrl == CINEMETA }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Poster(null, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
                Spacer(Modifier.width(8.dp))
                Text("Cinemeta (movie and series info)", color = Color.White, modifier = Modifier.weight(1f))
                TextButton(onClick = { requestAdd(CINEMETA) }, enabled = !adding) {
                    Text("Add", color = Color(0xFFE50914))
                }
            }
        }

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(addons, key = { it.baseUrl }) { addon ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                    Poster(addon.manifest.logo, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${addon.manifest.name} v${addon.manifest.version}", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(addon.manifest.types.joinToString(" · "), color = Color.Gray, fontSize = 12.sp)
                    }
                    IconButton(onClick = { pendingDelete = addon }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color.White)
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove addon") },
            text = { Text("Remove \"${target.manifest.name}\" from your addons?") },
            confirmButton = {
                TextButton(onClick = {
                    state.removeAddon(target.baseUrl)
                    pendingDelete = null
                }) {
                    Text("Remove", color = Color(0xFFE50914))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}
