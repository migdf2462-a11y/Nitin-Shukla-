package com.example.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.NoticeEntity
import com.example.data.local.RuleEntity
import com.example.data.prefs.MayaUserSettings
import com.example.ui.AiTaskState
import com.example.ui.MayaRoutes
import com.example.ui.theme.LocalMayaTheme
import com.example.ui.theme.MayaCard
import com.example.ui.theme.MayaPill
import com.example.ui.theme.MayaPrimaryButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MayaHomeDashboardScreen(
    settings: MayaUserSettings,
    memoriesCount: Int,
    docsCount: Int,
    rulesCount: Int,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val timeText = remember { SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date()) }
    val dateText = remember { SimpleDateFormat("EEEE, d MMM yyyy", Locale.getDefault()).format(Date()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MayaCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
            Column {
                Text(timeText, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.ExtraBold, color = palette.primary)
                Text(dateText, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Active Persona: ${settings.persona.replaceFirstChar { it.uppercase() }} · Vibe: ${settings.vibe}",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textPrimary,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DashboardStatCard("Memories", memoriesCount.toString(), Modifier.weight(1f)) {
                onNavigate(MayaRoutes.MEMORIES)
            }
            DashboardStatCard("Docs", docsCount.toString(), Modifier.weight(1f)) {
                onNavigate(MayaRoutes.DOCUMENTS)
            }
            DashboardStatCard("Rules", rulesCount.toString(), Modifier.weight(1f)) {
                onNavigate(MayaRoutes.MAYA_RULES)
            }
        }

        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Quick Launch", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MayaPrimaryButton("Ask Maya", { onNavigate(MayaRoutes.CHAT) }, Modifier.weight(1f))
                    MayaPrimaryButton("Image Studio", { onNavigate(MayaRoutes.MY_PICTURES) }, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MayaPrimaryButton("Play Games", { onNavigate(MayaRoutes.GAMES) }, Modifier.weight(1f))
                    MayaPrimaryButton("Whiteboard", { onNavigate(MayaRoutes.WHITEBOARD) }, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun DashboardStatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalMayaTheme.current.palette
    MayaCard(modifier = modifier, onClick = onClick) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, color = palette.primary)
            Text(label, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VibesScreen(
    currentVibe: String,
    aiState: AiTaskState,
    onSelectVibe: (String) -> Unit,
    onGenerateVibeBoost: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val vibes = listOf("Focused", "Chill", "Hustle", "Creative", "Night Owl", "Playful", "Study", "Calm")

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("Pick Your Vibe", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Maya adapts her tone, prompts, and energy to match how you feel right now.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    vibes.forEach { v ->
                        MayaPill(
                            text = v,
                            selected = v == currentVibe,
                            onClick = { onSelectVibe(v) },
                            modifier = Modifier.testTag("vibe_$v"),
                        )
                    }
                }
            }
        }

        MayaPrimaryButton(
            text = "Get a $currentVibe Pep Talk from Maya",
            onClick = {
                onGenerateVibeBoost("My current vibe is $currentVibe. Give me an energetic, short personalized message + 1 small action to take right now.")
            },
            modifier = Modifier.fillMaxWidth().testTag("vibe_boost_button"),
        )

        AiResultCard(title = "$currentVibe Check-In", aiState = aiState)
    }
}

@Composable
fun MayaRulesScreen(
    rules: List<RuleEntity>,
    aiState: AiTaskState,
    onSaveRule: (RuleEntity) -> Unit,
    onRunRule: (RuleEntity) -> Unit,
    onDeleteRule: (RuleEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    var showDialog by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var trigger by remember { mutableStateOf("") }
    var action by remember { mutableStateOf("") }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("New Maya Rule") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Rule Name") }, singleLine = true)
                    OutlinedTextField(value = trigger, onValueChange = { trigger = it }, label = { Text("When / Trigger (e.g. Morning 8 AM)") }, singleLine = true)
                    OutlinedTextField(value = action, onValueChange = { action = it }, label = { Text("Maya Action / Prompt") }, minLines = 2)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (title.isNotBlank() && action.isNotBlank()) {
                            onSaveRule(RuleEntity(title = title.trim(), triggerText = trigger.trim().ifBlank { "Manual" }, actionText = action.trim()))
                            title = ""; trigger = ""; action = ""
                            showDialog = false
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showDialog = false }) { Text("Cancel") } },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showDialog = true },
                containerColor = palette.primary,
                contentColor = Color.White,
                modifier = Modifier.testTag("rules_add_fab"),
            ) { Icon(Icons.Rounded.Add, contentDescription = "Add rule") }
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (aiState !is AiTaskState.Idle) {
                item { AiResultCard("Rule Output", aiState) }
            }
            if (rules.isEmpty()) {
                item {
                    MayaCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "No automation rules yet. Tap + to create morning briefings, study checks, or habit triggers you can run anytime.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary,
                        )
                    }
                }
            }
            items(rules, key = { it.id }) { rule ->
                MayaCard(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rule.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text("Trigger: ${rule.triggerText}", style = MaterialTheme.typography.labelSmall, color = palette.primary)
                            }
                            Switch(
                                checked = rule.enabled,
                                onCheckedChange = { onSaveRule(rule.copy(enabled = it)) },
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(rule.actionText, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                            IconButton(onClick = { onRunRule(rule) }) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Run rule", tint = palette.primary)
                            }
                            IconButton(onClick = { onDeleteRule(rule) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete rule", tint = palette.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NoticesScreen(
    notices: List<NoticeEntity>,
    onMarkAllRead: () -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MayaPill(
                text = "Mark Read",
                selected = false,
                onClick = onMarkAllRead,
                leadingContent = { Icon(Icons.Rounded.DoneAll, null, Modifier.size(16.dp), tint = palette.primary) },
            )
            MayaPill(
                text = "Clear All",
                selected = false,
                onClick = onClearAll,
                leadingContent = { Icon(Icons.Rounded.Delete, null, Modifier.size(16.dp), tint = palette.error) },
            )
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (notices.isEmpty()) {
                item {
                    MayaCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "No notifications yet. Anything new from Maya Rules or Memories appears here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary,
                        )
                    }
                }
            }
            items(notices, key = { it.id }) { item ->
                MayaCard(modifier = Modifier.fillMaxWidth(), elevated = !item.isRead) {
                    Column {
                        Text(item.category.uppercase(), style = MaterialTheme.typography.labelSmall, color = palette.primary, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(2.dp))
                        Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(item.body, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    }
                }
            }
        }
    }
}

@Composable
fun PcHubScreen(
    onAskRelay: (String) -> Unit,
    aiState: AiTaskState,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var relayText by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MayaCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("PC ⇄ Phone Quick Relay", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Draft snippets, terminal commands, or links here, then share to any desktop relay app or ask Maya to format them for your workstation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = relayText,
                    onValueChange = { relayText = it },
                    label = { Text("Text, URL, or command to relay") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("pc_hub_input"),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MayaPrimaryButton(
                        text = "Share",
                        onClick = {
                            if (relayText.isNotBlank()) {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, relayText)
                                }
                                context.startActivity(Intent.createChooser(intent, "Send to device"))
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    MayaPrimaryButton(
                        text = "Copy",
                        onClick = {
                            clipboard.setText(AnnotatedString(relayText))
                            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                MayaPrimaryButton(
                    text = "Optimize Command with Maya",
                    onClick = {
                        if (relayText.isNotBlank()) {
                            onAskRelay("Explain or turn this into a clean cross-platform desktop/shell command: $relayText")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        AiResultCard("Relay Assistant", aiState)
    }
}

@Composable
fun AiResultCard(
    title: String,
    aiState: AiTaskState,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    if (aiState is AiTaskState.Idle) return
    MayaCard(modifier = modifier.fillMaxWidth(), elevated = true) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = palette.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = palette.primary)
                if (aiState is AiTaskState.Loading) {
                    Spacer(Modifier.width(8.dp))
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                }
            }
            Spacer(Modifier.height(8.dp))
            val text = when (aiState) {
                is AiTaskState.Loading -> "Generating…"
                is AiTaskState.Streaming -> aiState.text
                is AiTaskState.Success -> aiState.text
                is AiTaskState.Error -> aiState.message
                AiTaskState.Idle -> ""
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (aiState is AiTaskState.Error) palette.error else palette.textPrimary,
            )
        }
    }
}
