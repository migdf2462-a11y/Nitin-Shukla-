package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.MemoryEntity
import com.example.ui.theme.LocalMayaTheme
import com.example.ui.theme.MayaCard
import com.example.ui.theme.MayaPill

private val memoryCategories = listOf("All", "Preference", "Work", "People", "Goal", "General")

@Composable
fun MemoriesScreen(
    memories: List<MemoryEntity>,
    autoLearnEnabled: Boolean = true,
    onToggleAutoLearn: (Boolean) -> Unit = {},
    onAddMemory: (String, String) -> Unit,
    onTogglePin: (MemoryEntity) -> Unit,
    onDeleteMemory: (MemoryEntity) -> Unit,
    onExtractFromChat: ((Int, String?) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var showAddDialog by remember { mutableStateOf(false) }
    var newMemoryText by remember { mutableStateOf("") }
    var newMemoryCategory by remember { mutableStateOf("General") }

    val filtered = remember(memories, search, selectedCategory) {
        memories.filter { m ->
            val matchCat = selectedCategory == "All" || m.category.equals(selectedCategory, ignoreCase = true)
            val matchQuery = search.isBlank() || m.content.contains(search, ignoreCase = true)
            matchCat && matchQuery
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Memory") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newMemoryText,
                        onValueChange = { newMemoryText = it },
                        label = { Text("What should Maya remember?") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("memory_dialog_input"),
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        memoryCategories.drop(1).forEach { cat ->
                            MayaPill(
                                text = cat,
                                selected = newMemoryCategory == cat,
                                onClick = { newMemoryCategory = cat },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newMemoryText.isNotBlank()) {
                            onAddMemory(newMemoryText.trim(), newMemoryCategory)
                            newMemoryText = ""
                            showAddDialog = false
                        }
                    },
                    modifier = Modifier.testTag("memory_dialog_save"),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = palette.primary,
                contentColor = Color.White,
                modifier = Modifier.testTag("memories_add_fab"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.cd_add_item))
            }
        },
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 16.dp),
        ) {
            MayaCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-Learn Memories (${memories.size} saved)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = if (autoLearnEnabled) "Maya har baat, pasand aur contacts khud seekhti rehti hai." else "Auto memory learning paused.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = autoLearnEnabled,
                        onCheckedChange = onToggleAutoLearn,
                        modifier = Modifier.testTag("memories_auto_learn_switch"),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search memories…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth().testTag("memories_search"),
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MayaPill(
                    text = "Extract from Chat",
                    selected = false,
                    onClick = {
                        onExtractFromChat { count, err ->
                            Toast.makeText(
                                context,
                                err ?: if (count > 0) "Extracted $count memories" else "Nothing new found",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    modifier = Modifier.testTag("memories_extract_button"),
                    leadingContent = {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp), tint = palette.primary)
                    },
                )
                memoryCategories.forEach { cat ->
                    MayaPill(
                        text = cat,
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (filtered.isEmpty()) {
                    item {
                        MayaCard(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                            Text(
                                text = stringResource(R.string.memories_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            )
                        }
                    }
                }
                items(filtered, key = { it.id }) { item ->
                    MayaCard(modifier = Modifier.fillMaxWidth(), elevated = item.pinned) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.category.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.primary,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = item.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textPrimary,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            IconButton(
                                onClick = { onTogglePin(item) },
                                modifier = Modifier.testTag("memory_pin_${item.id}"),
                            ) {
                                Icon(
                                    Icons.Rounded.PushPin,
                                    contentDescription = "Pin memory",
                                    tint = if (item.pinned) palette.primary else palette.disabled,
                                )
                            }
                            IconButton(
                                onClick = { onDeleteMemory(item) },
                                modifier = Modifier.testTag("memory_delete_${item.id}"),
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = stringResource(R.string.cd_delete_item),
                                    tint = palette.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
