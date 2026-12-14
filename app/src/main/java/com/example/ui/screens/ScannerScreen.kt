package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.AiTaskState
import com.example.ui.theme.LocalMayaTheme
import com.example.ui.theme.MayaCard
import com.example.ui.theme.MayaPill
import com.example.ui.theme.MayaPrimaryButton

private val scanModes = listOf(
    "Explain" to "Identify what is in this image and explain key details concisely.",
    "Read & Translate" to "Read all visible text accurately and translate/summarize it into clear English or Hinglish.",
    "Solve Math" to "Solve any problem or equation shown in this image step by step.",
    "QR / Barcode" to "Read any QR code, barcode, URL, or label information in this image.",
)

@Composable
fun ScannerScreen(
    aiState: AiTaskState,
    onAnalyzeBitmap: (Bitmap, String) -> Unit,
    onClearResult: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMayaTheme.current.palette
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasCameraPermission = granted }

    var selectedModeIdx by remember { mutableStateOf(0) }
    var customQuestion by remember { mutableStateOf("") }
    var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val bmp = runCatching {
                if (Build.VERSION.SDK_INT >= 28) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, _, _ ->
                        d.isMutableRequired = true
                    }
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                }
            }.getOrNull()
            if (bmp != null) {
                capturedBitmap = bmp
                val prompt = customQuestion.ifBlank { scanModes[selectedModeIdx].second }
                onAnalyzeBitmap(bmp, prompt)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Mode chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            scanModes.forEachIndexed { idx, (label, _) ->
                MayaPill(
                    text = label,
                    selected = selectedModeIdx == idx,
                    onClick = { selectedModeIdx = idx },
                    modifier = Modifier.testTag("scanner_mode_$idx"),
                )
            }
        }

        // Camera Preview or Captured Photo Card
        MayaCard(
            modifier = Modifier.fillMaxWidth().height(270.dp),
            contentPadding = 8.dp,
        ) {
            when {
                capturedBitmap != null -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Image(
                            bitmap = capturedBitmap!!.asImageBitmap(),
                            contentDescription = "Captured scan preview",
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }

                hasCameraPermission -> {
                    AndroidView(
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)),
                        factory = { ctx ->
                            val previewView = PreviewView(ctx)
                            val future = ProcessCameraProvider.getInstance(ctx)
                            future.addListener(
                                {
                                    runCatching {
                                        val provider = future.get()
                                        val preview = Preview.Builder().build().also {
                                            it.surfaceProvider = previewView.surfaceProvider
                                        }
                                        val capture = ImageCapture.Builder().build()
                                        imageCapture = capture
                                        provider.unbindAll()
                                        provider.bindToLifecycle(
                                            lifecycleOwner,
                                            CameraSelector.DEFAULT_BACK_CAMERA,
                                            preview,
                                            capture,
                                        )
                                    }
                                },
                                ContextCompat.getMainExecutor(ctx),
                            )
                            previewView
                        },
                    )
                    DisposableEffect(lifecycleOwner) {
                        onDispose {
                            runCatching {
                                ProcessCameraProvider.getInstance(context).get().unbindAll()
                            }
                        }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Rounded.QrCodeScanner,
                            contentDescription = null,
                            tint = palette.primary,
                            modifier = Modifier.size(44.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.camera_permission_needed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        MayaPrimaryButton(
                            text = stringResource(R.string.grant_permission),
                            onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                            modifier = Modifier.testTag("scanner_grant_camera"),
                        )
                    }
                }
            }
        }

        OutlinedTextField(
            value = customQuestion,
            onValueChange = { customQuestion = it },
            modifier = Modifier.fillMaxWidth().testTag("scanner_custom_prompt"),
            label = { Text("Optional question about this scan") },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (capturedBitmap != null) {
                OutlinedButton(
                    onClick = {
                        capturedBitmap = null
                        onClearResult()
                    },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("scanner_retake_button"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Retake")
                }
            } else if (hasCameraPermission) {
                MayaPrimaryButton(
                    text = "Scan Camera",
                    onClick = {
                        val cap = imageCapture ?: return@MayaPrimaryButton
                        cap.takePicture(
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) {
                                    val buffer = image.planes[0].buffer
                                    val bytes = ByteArray(buffer.remaining())
                                    buffer.get(bytes)
                                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                    image.close()
                                    if (bmp != null) {
                                        capturedBitmap = bmp
                                        val prompt = customQuestion.ifBlank { scanModes[selectedModeIdx].second }
                                        onAnalyzeBitmap(bmp, prompt)
                                    }
                                }

                                override fun onError(exception: ImageCaptureException) {}
                            },
                        )
                    },
                    modifier = Modifier.weight(1f).testTag("scanner_capture_button"),
                )
            }

            OutlinedButton(
                onClick = {
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier.weight(1f).height(48.dp).testTag("scanner_pick_gallery"),
            ) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Photo Picker")
            }
        }

        if (capturedBitmap != null) {
            MayaPrimaryButton(
                text = "Re-analyze with ${scanModes[selectedModeIdx].first}",
                onClick = {
                    val bmp = capturedBitmap ?: return@MayaPrimaryButton
                    onAnalyzeBitmap(bmp, customQuestion.ifBlank { scanModes[selectedModeIdx].second })
                },
                modifier = Modifier.fillMaxWidth().testTag("scanner_reanalyze"),
            )
        }

        // Result Card
        if (aiState !is AiTaskState.Idle) {
            MayaCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = palette.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Maya Vision Result",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.primary,
                        )
                        if (aiState is AiTaskState.Loading) {
                            Spacer(Modifier.width(8.dp))
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val text = when (aiState) {
                        is AiTaskState.Loading -> "Scanning image…"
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
    }
}
