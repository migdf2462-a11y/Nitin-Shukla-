package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.CodeProjectEntity
import com.example.data.local.DocumentEntity
import com.example.data.local.GeneratedImageEntity
import com.example.data.local.MarketWatchEntity
import com.example.data.local.MarketingItemEntity
import com.example.ui.AiTaskState
import com.example.ui.ImageGenState
import com.example.ui.theme.LocalMayaTheme
import com.example.ui.theme.MayaCard
import com.example.ui.theme.MayaPill
import com.example.ui.theme.MayaPrimaryButton
import java.io.File

@Composable
fun MarketsScreen(
    watchlist: List<MarketWatchEntity>,
    aiState: AiTaskState,
    onSaveWatch: (MarketWatchEntity) -> Unit,
    onDeleteWatch: (MarketWatchEntity) -> Unit,
    onAnalyzeMarket: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    var showAdd by remember { mutableStateOf(false) }
    var symbol by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var analysisQuery by remember { mutableStateOf("") }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add to Watchlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = symbol, onValueChange = { symbol = it }, label = { Text("Ticker (e.g. NIFTY50, BTC, NVDA)") }, singleLine = true)
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Thesis / Target Note") })
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (symbol.isNotBlank()) {
                            onSaveWatch(MarketWatchEntity(symbol = symbol.trim().uppercase(), name = name.trim().ifBlank { symbol.trim() }, targetNote = note.trim()))
                            symbol = ""; name = ""; note = ""
                            showAdd = false
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }, containerColor = palette.primary, contentColor = Color.White) {
                Icon(Icons.Rounded.Add, contentDescription = "Add ticker")
            }
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                MayaCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("AI Market & Trading Analyst", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = analysisQuery,
                            onValueChange = { analysisQuery = it },
                            label = { Text("Ask about any stock, crypto, risk strategy, or watchlist") },
                            modifier = Modifier.fillMaxWidth().testTag("markets_query_input"),
                        )
                        MayaPrimaryButton(
                            text = "Analyze with Maya",
                            onClick = {
                                val tickers = watchlist.joinToString { "${it.symbol} (${it.targetNote})" }
                                val q = analysisQuery.ifBlank { "Give me a structured risk-reward & fundamentals checklist for my watchlist: $tickers" }
                                onAnalyzeMarket(q)
                            },
                            modifier = Modifier.fillMaxWidth().testTag("markets_analyze_btn"),
                        )
                    }
                }
            }
            item { AiResultCard("Market Analysis", aiState) }
            if (watchlist.isEmpty()) {
                item {
                    MayaCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Your watchlist is empty. Tap + to track symbols and targets.", color = palette.textSecondary)
                    }
                }
            }
            items(watchlist, key = { it.id }) { item ->
                MayaCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.symbol, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = palette.primary)
                            Text(item.name, style = MaterialTheme.typography.bodySmall)
                            if (item.targetNote.isNotBlank()) {
                                Text(item.targetNote, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                            }
                        }
                        IconButton(onClick = { onAnalyzeMarket("Give a concise bullish vs bearish breakdown and key levels/risks to watch for ${item.symbol} (${item.name}). Note: ${item.targetNote}") }) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = "Analyze", tint = palette.primary)
                        }
                        IconButton(onClick = { onDeleteWatch(item) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = palette.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MarketingScreen(
    items: List<MarketingItemEntity>,
    aiState: AiTaskState,
    onSaveItem: (MarketingItemEntity) -> Unit,
    onDeleteItem: (MarketingItemEntity) -> Unit,
    onGenerateCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    var selectedTab by remember { mutableStateOf("Campaign") }
    var showAdd by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }
    var promptTopic by remember { mutableStateOf("") }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add $selectedTab") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") })
                    OutlinedTextField(value = detail, onValueChange = { detail = it }, label = { Text("Details / Notes") }, minLines = 2)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (title.isNotBlank()) {
                            onSaveItem(MarketingItemEntity(kind = selectedTab, title = title.trim(), detail = detail.trim()))
                            title = ""; detail = ""
                            showAdd = false
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }, containerColor = palette.primary, contentColor = Color.White) {
                Icon(Icons.Rounded.Add, contentDescription = "Add marketing item")
            }
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    listOf("Campaign", "Lead", "Calendar").forEach { kind ->
                        MayaPill(text = kind, selected = selectedTab == kind, onClick = { selectedTab = kind })
                    }
                }
            }
            item {
                MayaCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("AI Growth & Content Studio", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = promptTopic,
                            onValueChange = { promptTopic = it },
                            label = { Text("Product, offer, or audience") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        MayaPrimaryButton(
                            text = "Generate $selectedTab Plan",
                            onClick = {
                                val topic = promptTopic.ifBlank { "My mobile app launch" }
                                onGenerateCopy("Create a practical, high-converting $selectedTab strategy + 3 hooks for: $topic")
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            item { AiResultCard("Marketing AI", aiState) }
            val filtered = items.filter { it.kind == selectedTab }
            items(filtered, key = { it.id }) { item ->
                MayaCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            if (item.detail.isNotBlank()) Text(item.detail, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                        IconButton(onClick = { onDeleteItem(item) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = palette.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DocumentsScreen(
    docs: List<DocumentEntity>,
    aiState: AiTaskState,
    onSaveDoc: (DocumentEntity) -> Unit,
    onDeleteDoc: (DocumentEntity) -> Unit,
    onAiAssistDoc: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    var editingDoc by remember { mutableStateOf<DocumentEntity?>(null) }

    if (editingDoc != null) {
        var title by remember(editingDoc) { mutableStateOf(editingDoc!!.title) }
        var body by remember(editingDoc) { mutableStateOf(editingDoc!!.body) }
        AlertDialog(
            onDismissRequest = { editingDoc = null },
            title = { Text(if (editingDoc!!.id == 0L) "New Document" else "Edit Document") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Markdown / Note body") }, minLines = 5)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (title.isNotBlank()) {
                            onSaveDoc(editingDoc!!.copy(title = title.trim(), body = body))
                            editingDoc = null
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingDoc = null }) { Text("Cancel") } },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { editingDoc = DocumentEntity(title = "", body = "") },
                containerColor = palette.primary,
                contentColor = Color.White,
            ) { Icon(Icons.Rounded.Add, contentDescription = "New document") }
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { AiResultCard("Document Assistant", aiState) }
            if (docs.isEmpty()) {
                item {
                    MayaCard(modifier = Modifier.fillMaxWidth()) {
                        Text("No documents yet. Tap + to create notes, drafts, or meeting logs.", color = palette.textSecondary)
                    }
                }
            }
            items(docs, key = { it.id }) { doc ->
                MayaCard(modifier = Modifier.fillMaxWidth(), onClick = { editingDoc = doc }) {
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(doc.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            IconButton(onClick = { onAiAssistDoc("Summarize and extract key action items from this note:\nTitle: ${doc.title}\n${doc.body}") }) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = "Summarize", tint = palette.primary)
                            }
                            IconButton(onClick = { onDeleteDoc(doc) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = palette.error)
                            }
                        }
                        if (doc.body.isNotBlank()) {
                            Text(doc.body.take(180), style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MyPicturesScreen(
    images: List<GeneratedImageEntity>,
    imageGenState: ImageGenState,
    onGenerateImage: (String, Bitmap?) -> Unit,
    onDeleteImage: (GeneratedImageEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val context = LocalContext.current
    var prompt by remember { mutableStateOf("") }
    var referenceBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            referenceBitmap = runCatching {
                if (Build.VERSION.SDK_INT >= 28) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, _, _ ->
                        d.isMutableRequired = true
                    }
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                }
            }.getOrNull()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            MayaCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Maya Image Studio", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text("Describe an image to create or edit") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("images_prompt_input"),
                    )
                    if (referenceBitmap != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Image(
                                bitmap = referenceBitmap!!.asImageBitmap(),
                                contentDescription = "Reference image",
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                                contentScale = ContentScale.Crop,
                            )
                            Text("Editing selected image", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { referenceBitmap = null }) { Text("Clear") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.height(48.dp),
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Edit Photo")
                        }
                        MayaPrimaryButton(
                            text = if (imageGenState is ImageGenState.Loading) "Generating…" else "Generate",
                            onClick = { onGenerateImage(prompt.trim(), referenceBitmap) },
                            enabled = prompt.isNotBlank() && imageGenState !is ImageGenState.Loading,
                            modifier = Modifier.weight(1f).testTag("images_generate_button"),
                        )
                    }

                    when (imageGenState) {
                        is ImageGenState.Loading -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text("Generating artwork (30–60s)…", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                            }
                        }
                        is ImageGenState.Error -> {
                            Text(imageGenState.message, style = MaterialTheme.typography.bodySmall, color = palette.error)
                        }
                        else -> Unit
                    }
                }
            }
        }

        items(images, key = { it.id }) { img ->
            MayaCard(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        AsyncImage(
                            model = File(img.filePath),
                            contentDescription = img.prompt,
                            modifier = Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(img.prompt, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onDeleteImage(img) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete image", tint = palette.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CodeProjectsScreen(
    projects: List<CodeProjectEntity>,
    aiState: AiTaskState,
    onSaveProject: (CodeProjectEntity) -> Unit,
    onDeleteProject: (CodeProjectEntity) -> Unit,
    onAskCodeAi: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    var editing by remember { mutableStateOf<CodeProjectEntity?>(null) }

    if (editing != null) {
        var name by remember(editing) { mutableStateOf(editing!!.name) }
        var lang by remember(editing) { mutableStateOf(editing!!.language) }
        var code by remember(editing) { mutableStateOf(editing!!.code) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Code Project") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Project Name") }, singleLine = true)
                    OutlinedTextField(value = lang, onValueChange = { lang = it }, label = { Text("Language (Kotlin/Python/JS)") }, singleLine = true)
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Code Snippet") }, minLines = 5)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (name.isNotBlank()) {
                            onSaveProject(editing!!.copy(name = name.trim(), language = lang.trim().ifBlank { "Kotlin" }, code = code))
                            editing = null
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { editing = CodeProjectEntity(name = "", language = "Kotlin", code = "") },
                containerColor = palette.primary,
                contentColor = Color.White,
            ) { Icon(Icons.Rounded.Add, contentDescription = "New code project") }
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { AiResultCard("Coding Sub-Agent", aiState) }
            if (projects.isEmpty()) {
                item {
                    MayaCard(modifier = Modifier.fillMaxWidth()) {
                        Text("No code projects yet. Tap + to store snippets and review or debug them with Maya.", color = palette.textSecondary)
                    }
                }
            }
            items(projects, key = { it.id }) { proj ->
                MayaCard(modifier = Modifier.fillMaxWidth(), onClick = { editing = proj }) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Code, contentDescription = null, tint = palette.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(proj.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(proj.language, style = MaterialTheme.typography.labelSmall, color = palette.primary)
                        }
                        if (proj.code.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = proj.code.take(200),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = palette.textSecondary,
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { onAskCodeAi("Review, debug, and suggest improvements for this ${proj.language} code (${proj.name}):\n```\n${proj.code}\n```") }) {
                                Text("Review AI")
                            }
                            IconButton(onClick = { onDeleteProject(proj) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete project", tint = palette.error)
                            }
                        }
                    }
                }
            }
        }
    }
}
