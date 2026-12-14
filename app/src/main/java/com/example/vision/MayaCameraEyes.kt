package com.example.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.theme.LocalMayaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

private const val TAG = "MayaCameraEyes"

class MayaCameraEyesController {
    @Volatile
    private var imageCapture: ImageCapture? = null

    @Volatile
    private var isBound: Boolean = false

    fun bindToLifecycle(
        context: Context,
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        useFrontCamera: Boolean,
    ) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                runCatching {
                    val provider = future.get()
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()

                    val preferredSelector = if (useFrontCamera) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
                    val fallbackSelector = if (useFrontCamera) {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    } else {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    }
                    val selector = when {
                        runCatching { provider.hasCamera(preferredSelector) }.getOrDefault(false) -> preferredSelector
                        runCatching { provider.hasCamera(fallbackSelector) }.getOrDefault(false) -> fallbackSelector
                        else -> preferredSelector
                    }

                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                    imageCapture = capture
                    isBound = true
                }.onFailure { e ->
                    Log.w(TAG, "CameraX bind failed", e)
                    imageCapture = null
                    isBound = false
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    fun unbind(context: Context) {
        imageCapture = null
        isBound = false
        runCatching {
            ProcessCameraProvider.getInstance(context).get().unbindAll()
        }
    }

    fun isReady(): Boolean = isBound && imageCapture != null

    suspend fun captureBitmap(
        context: Context,
        maxDimensionPx: Int = 768,
    ): Bitmap? {
        val cap = imageCapture ?: return null
        val captured: Pair<ByteArray, Int>? = withTimeoutOrNull(3_500L) {
            suspendCancellableCoroutine { cont ->
                cap.takePicture(
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            val bytes = runCatching {
                                val buffer = image.planes[0].buffer
                                ByteArray(buffer.remaining()).also { buffer.get(it) }
                            }.getOrNull()
                            val rotation = image.imageInfo.rotationDegrees
                            image.close()
                            if (cont.isActive) {
                                cont.resume(if (bytes != null) bytes to rotation else null)
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            Log.w(TAG, "Maya Eyes frame capture error", exception)
                            if (cont.isActive) cont.resume(null)
                        }
                    },
                )
            }
        }
        val (jpegBytes, rotationDeg) = captured ?: return null
        return withContext(Dispatchers.Default) {
            decodeAndOrientBitmap(jpegBytes, rotationDeg, maxDimensionPx)
        }
    }

    private fun decodeAndOrientBitmap(
        bytes: ByteArray,
        rotationDeg: Int,
        maxDimensionPx: Int,
    ): Bitmap? {
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val rotated = if (rotationDeg != 0) {
            val matrix = Matrix().apply { postRotate(rotationDeg.toFloat()) }
            val r = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (r !== raw) raw.recycle()
            r
        } else {
            raw
        }

        val maxSide = maxOf(rotated.width, rotated.height)
        if (maxSide <= maxDimensionPx) return rotated

        val scale = maxDimensionPx.toFloat() / maxSide.toFloat()
        val dstW = (rotated.width * scale).toInt().coerceAtLeast(1)
        val dstH = (rotated.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(rotated, dstW, dstH, true)
        if (scaled !== rotated) rotated.recycle()
        return scaled
    }
}

@Composable
fun MayaEyesPipCard(
    controller: MayaCameraEyesController,
    useFrontCamera: Boolean,
    onFlipCamera: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val palette = LocalMayaTheme.current.palette
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(lifecycleOwner, useFrontCamera) {
        controller.bindToLifecycle(
            context = context,
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            useFrontCamera = useFrontCamera,
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            controller.unbind(context)
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "maya_eyes_live")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
        label = "dot_alpha",
    )

    Box(
        modifier = modifier
            .width(106.dp)
            .height(142.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black)
            .border(1.5.dp, palette.primary.copy(alpha = 0.75f), RoundedCornerShape(18.dp))
            .testTag("home_maya_eyes_pip"),
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize(),
        )

        // Transparent active-camera badge
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black.copy(alpha = 0.58f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .alpha(dotAlpha)
                    .clip(CircleShape)
                    .background(Color(0xFF22C55E)),
            )
            Text(
                text = if (useFrontCamera) "SEE" else "CAM",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold,
            )
        }

        // Bottom flip & close controls (each 48dp touch target)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.72f),
                    )
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onFlipCamera,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("home_maya_eyes_flip"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Cameraswitch,
                    contentDescription = stringResource(R.string.cd_flip_camera),
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("home_maya_eyes_close"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close_maya_eyes),
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
