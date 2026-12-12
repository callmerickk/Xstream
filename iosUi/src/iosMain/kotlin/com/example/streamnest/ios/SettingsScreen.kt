package com.example.streamnest.ios

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.Foundation.NSBundle
import platform.Foundation.NSNumber
import platform.Foundation.NSUserDefaults

private val Accent = Color(0xFFE50914)
private val DarkSurface = Color(0xFF1A1A1A)

object SubtitlePrefs {
    private const val KEY_ENABLED = "xstream.subs.on"
    private const val KEY_LANGUAGE = "xstream.subs.lang"
    private const val DEFAULT_ENABLED = true
    private const val DEFAULT_LANGUAGE = "eng"

    private val defaults = NSUserDefaults.standardUserDefaults

    private val _enabled = MutableStateFlow(readEnabled())
    val enabledFlow: StateFlow<Boolean> = _enabled

    private val _language = MutableStateFlow(readLanguage())
    val languageFlow: StateFlow<String> = _language

    var enabled: Boolean
        get() = readEnabled()
        set(value) {
            defaults.setBool(value, forKey = KEY_ENABLED)
            _enabled.value = value
        }

    var language: String
        get() = readLanguage()
        set(value) {
            defaults.setObject(value, forKey = KEY_LANGUAGE)
            _language.value = value
        }

    private fun readEnabled(): Boolean {
        val stored = defaults.objectForKey(KEY_ENABLED)
        return if (stored == null) DEFAULT_ENABLED else defaults.boolForKey(KEY_ENABLED)
    }

    private fun readLanguage(): String =
        defaults.stringForKey(KEY_LANGUAGE) ?: DEFAULT_LANGUAGE
}

private val LanguageOptions = listOf(
    "eng" to "English",
    "hin" to "Hindi",
    "tel" to "Telugu",
    "tam" to "Tamil",
    "spa" to "Spanish",
    "fra" to "French"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onAddons: () -> Unit) {
    val subsEnabled by SubtitlePrefs.enabledFlow.collectAsState()
    val subsLanguage by SubtitlePrefs.languageFlow.collectAsState()
    val history by WatchHistory.entries.collectAsState()
    val myList by MyList.items.collectAsState()
    var confirmClearHistory by remember { mutableStateOf(false) }
    var confirmClearList by remember { mutableStateOf(false) }
    val version = remember {
        NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String
            ?: "dev"
    }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontSize = 20.sp) },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("←", fontSize = 20.sp)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = padding
        ) {
            item {
                SectionHeader("Addons")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onAddons)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Addons", color = Color.White, fontSize = 16.sp)
                    Text("›", color = Color.Gray, fontSize = 18.sp)
                }
            }

            item { SectionHeader("Subtitles") }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enabled", color = Color.White, fontSize = 16.sp)
                    Switch(
                        checked = subsEnabled,
                        onCheckedChange = { SubtitlePrefs.enabled = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = Accent)
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LanguageOptions.forEach { (code, name) ->
                        FilterChip(
                            selected = subsLanguage == code,
                            onClick = { SubtitlePrefs.language = code },
                            label = { Text(name) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = DarkSurface,
                                labelColor = Color.White,
                                selectedContainerColor = Accent,
                                selectedLabelColor = Color.White
                            )
                        )
                    }
                }
            }

            item { SectionHeader("Your data") }
            item {
                TextButton(
                    onClick = { confirmClearHistory = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = Accent),
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    Text("Clear continue watching (${history.size})")
                }
            }
            item {
                TextButton(
                    onClick = { confirmClearList = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = Accent),
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    Text("Clear my list (${myList.size})")
                }
            }

            item {
                SectionHeader("About")
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text("Xstream for iPhone", color = Color.White, fontSize = 16.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Version $version", color = Color.Gray, fontSize = 14.sp)
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }

    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("Clear continue watching?") },
            text = { Text("This removes every entry from your continue watching history.") },
            confirmButton = {
                TextButton(onClick = {
                    WatchHistory.entries.value.forEach { entry ->
                        WatchHistory.remove(entry.meta.id)
                    }
                    confirmClearHistory = false
                }) {
                    Text("Clear", color = Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearHistory = false }) {
                    Text("Cancel", color = Color.White)
                }
            },
            containerColor = DarkSurface,
            titleContentColor = Color.White,
            textContentColor = Color.White
        )
    }

    if (confirmClearList) {
        AlertDialog(
            onDismissRequest = { confirmClearList = false },
            title = { Text("Clear my list?") },
            text = { Text("This removes every item from your list.") },
            confirmButton = {
                TextButton(onClick = {
                    MyList.items.value.forEach { meta ->
                        MyList.remove(meta.id)
                    }
                    confirmClearList = false
                }) {
                    Text("Clear", color = Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearList = false }) {
                    Text("Cancel", color = Color.White)
                }
            },
            containerColor = DarkSurface,
            titleContentColor = Color.White,
            textContentColor = Color.White
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        color = Accent,
        fontSize = 14.sp,
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp)
    )
}
