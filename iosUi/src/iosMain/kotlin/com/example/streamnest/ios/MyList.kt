package com.example.streamnest.ios

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.streamnest.Meta
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import platform.Foundation.NSUserDefaults

object MyList {
    private const val KEY = "xstream.mylist"
    private val json = Json { ignoreUnknownKeys = true }

    private val _items = MutableStateFlow<List<Meta>>(emptyList())
    val items: StateFlow<List<Meta>> = _items.asStateFlow()

    private var itemsCache: List<Meta> = emptyList()

    init {
        load()
    }

    private fun load() {
        itemsCache = try {
            val data = NSUserDefaults.standardUserDefaults.stringForKey(KEY)
            if (data.isNullOrEmpty()) {
                emptyList()
            } else {
                json.decodeFromString(ListSerializer(Meta.serializer()), data)
            }
        } catch (e: Exception) {
            emptyList()
        }
        _items.value = itemsCache
    }

    private fun save() {
        try {
            val data = json.encodeToString(ListSerializer(Meta.serializer()), itemsCache)
            NSUserDefaults.standardUserDefaults.setObject(data, forKey = KEY)
        } catch (e: Exception) {
            // Ignore save errors
        }
    }

    fun contains(id: String): Boolean {
        return itemsCache.any { it.id == id }
    }

    fun toggle(meta: Meta) {
        itemsCache = if (contains(meta.id)) {
            itemsCache.filter { it.id != meta.id }
        } else {
            listOf(meta) + itemsCache
        }
        if (itemsCache.size > 200) {
            itemsCache = itemsCache.take(200)
        }
        _items.value = itemsCache
        save()
    }

    fun remove(id: String) {
        itemsCache = itemsCache.filter { it.id != id }
        _items.value = itemsCache
        save()
    }
}

@Composable
fun MyListRow(onOpen: (Meta) -> Unit) {
    val items by MyList.items.collectAsState()

    if (items.isEmpty()) {
        return
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "My list",
            color = Color.White,
            fontSize = 16.sp,
            modifier = Modifier.padding(start = 12.dp, bottom = 8.dp)
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(items) { meta ->
                Column(modifier = Modifier.width(110.dp)) {
                    Poster(
                        url = meta.poster,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpen(meta) }
                    )

                    Text(
                        text = meta.name,
                        color = Color.White,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun MyListButton(meta: Meta) {
    val items by MyList.items.collectAsState()
    val isInMyList = items.any { it.id == meta.id }

    OutlinedButton(
        onClick = { MyList.toggle(meta) }
    ) {
        Text(
            text = if (isInMyList) "✓ In my list" else "+ My list",
            color = Color.White
        )
    }
}
