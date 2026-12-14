package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalMayaTheme

data class LiveCodeBuildState(
    val isActive: Boolean = false,
    val isMinimized: Boolean = false,
    val projectName: String = "",
    val promptText: String = "",
    val statusText: String = "",
    val streamedCode: String = "",
    val savedFileUrl: String? = null,
    val isCompleted: Boolean = false,
    val languageLabel: String = "HTML",
    val fileName: String = "index.html",
)

@Composable
fun HomeLiveCodeOverlay(
    state: LiveCodeBuildState,
    onToggleMinimize: () -> Unit,
    onDismiss: () -> Unit,
    onOpenWebsite: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.isActive) return
    val palette = LocalMayaTheme.current.palette
    val scrollState = rememberScrollState()

    val pulseInf = rememberInfiniteTransition(label = "live_code_pulse")
    val dotAlpha by pulseInf.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dot_alpha",
    )

    LaunchedEffect(state.streamedCode.length, state.isMinimized) {
        if (!state.isMinimized && state.streamedCode.isNotEmpty()) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Borderless translucent code stream overlay so Maya remains crisp & visible thinking/gesturing
        AnimatedVisibility(
            visible = !state.isMinimized,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 56.dp, bottom = 188.dp, start = 12.dp, end = 12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF040814).copy(alpha = 0.22f),
                                Color(0xFF050A18).copy(alpha = 0.34f),
                            )
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Code,
                        contentDescription = null,
                        tint = palette.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${state.languageLabel}: ${state.projectName} — ${state.promptText}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = Color(0xFFE2E8F0).copy(alpha = 0.90f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(6.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scrollState),
                ) {
                    val codeDisplay = state.streamedCode.ifBlank {
                        "Planning ${state.projectName}...\nWRITE ${state.fileName}\n"
                    }
                    Text(
                        text = codeDisplay,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp,
                        ),
                        color = Color(0xFFF1F5F9).copy(alpha = 0.86f),
                    )
                    if (state.isCompleted) {
                        Spacer(Modifier.height(6.dp))
                        val doneLine = if (state.languageLabel.equals("HTML", ignoreCase = true)) {
                            "STEP_DONE · READY\nDONE ${state.projectName} taiyaar hai!"
                        } else {
                            "STEP_DONE · SAVED\nDONE ${state.fileName} Code Studio mein save ho gaya!"
                        }
                        Text(
                            text = doneLine,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = palette.success,
                        )
                    }
                }

                if (state.isCompleted && !state.savedFileUrl.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(palette.primary.copy(alpha = 0.92f))
                                .clickable(role = Role.Button) {
                                    onOpenWebsite(state.savedFileUrl)
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                .testTag("home_code_open_btn"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInBrowser,
                                contentDescription = "Open built project",
                                tint = Color(0xFF06101F),
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = if (state.savedFileUrl.startsWith("route:")) "Open Code Studio" else "Open Live View",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF06101F),
                            )
                        }
                    }
                }
            }
        }

        // Top Floating Status Strip: "Creating <project>" + "Minimize" toggle
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF091225).copy(alpha = 0.90f))
                    .border(1.dp, palette.primary.copy(alpha = 0.50f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("home_code_status_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (state.isCompleted) palette.success
                            else palette.primary.copy(alpha = dotAlpha)
                        ),
                )
                Column {
                    Text(
                        text = if (state.isCompleted) "Ready ${state.projectName}" else "Creating ${state.projectName}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (state.statusText.isNotBlank()) {
                        Text(
                            text = state.statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF091225).copy(alpha = 0.90f))
                        .border(1.dp, palette.border, RoundedCornerShape(18.dp))
                        .clickable(role = Role.Button, onClick = onToggleMinimize)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("home_code_minimize_btn"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (state.isMinimized) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                        contentDescription = if (state.isMinimized) "Show code" else "Minimize code",
                        tint = palette.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (state.isMinimized) "Code" else "Minimize",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF091225).copy(alpha = 0.88f))
                        .border(1.dp, palette.border, CircleShape)
                        .testTag("home_code_close_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close live code builder",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
