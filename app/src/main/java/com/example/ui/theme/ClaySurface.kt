package com.example.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun Modifier.mayaSurface(
    cornerRadiusDp: Float? = null,
    accentGlow: Color? = null,
    elevated: Boolean = false,
): Modifier {
    val tokens = LocalMayaTheme.current
    val palette = tokens.palette
    val rDp = cornerRadiusDp ?: tokens.cornerStyle.baseRadiusDp
    val shape = RoundedCornerShape(rDp.dp)
    val fillStart = if (elevated) palette.elevated else palette.surface
    val fillEnd = if (elevated) palette.surface else palette.backgroundAlt

    return when (tokens.surfaceStyle) {
        MayaSurfaceStyle.CLAY -> {
            val topHighlight = if (palette.isLight) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.14f)
            val shadowCol = if (palette.isLight) Color(0xFF7B90C8).copy(alpha = 0.36f) else Color.Black.copy(alpha = 0.55f)
            this
                .shadow(
                    elevation = if (elevated) 14.dp else 10.dp,
                    shape = shape,
                    ambientColor = accentGlow ?: shadowCol,
                    spotColor = accentGlow ?: shadowCol,
                )
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            fillStart,
                            if (palette.isLight) fillStart.copy(alpha = 0.96f) else fillEnd,
                        )
                    )
                )
                .border(
                    width = 1.5.dp,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            topHighlight,
                            palette.border.copy(alpha = if (palette.isLight) 0.55f else 0.7f),
                        )
                    ),
                    shape = shape,
                )
                .drawBehind {
                    val radiusPx = rDp.dp.toPx()
                    drawRoundRect(
                        color = topHighlight.copy(alpha = if (palette.isLight) 0.45f else 0.08f),
                        topLeft = Offset(2f, 2f),
                        size = size.copy(width = (size.width - 4f).coerceAtLeast(0f), height = (size.height * 0.35f).coerceAtLeast(0f)),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                }
        }

        MayaSurfaceStyle.SOFT -> {
            val shadowCol = if (palette.isLight) Color(0xFF8FA2CE).copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.4f)
            this
                .shadow(elevation = 6.dp, shape = shape, ambientColor = shadowCol, spotColor = shadowCol)
                .clip(shape)
                .background(fillStart)
                .border(1.dp, palette.border.copy(alpha = 0.55f), shape)
        }

        MayaSurfaceStyle.GLASS -> {
            val glassFill = if (palette.isLight) Color.White.copy(alpha = 0.74f) else palette.surface.copy(alpha = 0.74f)
            val rim = if (palette.isLight) Color.White.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.16f)
            this
                .shadow(elevation = 8.dp, shape = shape)
                .clip(shape)
                .background(glassFill)
                .border(1.dp, rim, shape)
        }

        MayaSurfaceStyle.FLAT -> {
            this
                .clip(shape)
                .background(fillStart)
                .border(1.dp, palette.border, shape)
        }
    }
}

@Composable
fun MayaCard(
    modifier: Modifier = Modifier,
    cornerRadiusDp: Float? = null,
    elevated: Boolean = false,
    accentGlow: Color? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val tokens = LocalMayaTheme.current
    val rDp = cornerRadiusDp ?: tokens.cornerStyle.baseRadiusDp
    val shape = RoundedCornerShape(rDp.dp)
    val baseModifier = modifier
        .mayaSurface(cornerRadiusDp = rDp, accentGlow = accentGlow, elevated = elevated)
        .let { m ->
            if (onClick != null) {
                m.clickable(role = Role.Button, onClick = onClick)
            } else {
                m
            }
        }
        .padding(contentPadding)

    Box(modifier = baseModifier, content = content)
}

@Composable
fun MayaPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingContent: (@Composable () -> Unit)? = null,
) {
    val palette = LocalMayaTheme.current.palette
    val shape: Shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = 40.dp),
        shape = shape,
        color = if (selected) palette.primary else palette.surface,
        contentColor = if (selected) Color.White else palette.textPrimary,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) palette.primary else palette.border,
        ),
        shadowElevation = if (selected) 6.dp else 2.dp,
    ) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingContent != null) {
                leadingContent()
                androidx.compose.foundation.layout.Spacer(Modifier.padding(end = 6.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun MayaPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color? = null,
) {
    val tokens = LocalMayaTheme.current
    val palette = tokens.palette
    val bg = containerColor ?: palette.primary
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = 48.dp),
        shape = RoundedCornerShape(tokens.cornerStyle.baseRadiusDp.coerceAtMost(24f).dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = bg,
            contentColor = Color.White,
            disabledContainerColor = palette.disabled.copy(alpha = 0.4f),
            disabledContentColor = palette.textSecondary,
        ),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = if (tokens.surfaceStyle == MayaSurfaceStyle.CLAY) 6.dp else 2.dp,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}
