package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalMayaTheme
import com.example.ui.theme.MayaCard
import com.example.ui.theme.MayaPrimaryButton

@Composable
fun LockOverlayScreen(
    expectedPin: String,
    onUnlocked: () -> Unit,
) {
    BackHandler {
        // Prevent exiting app when locked
    }
    val palette = LocalMayaTheme.current.palette
    var pinInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier.fillMaxSize().background(palette.background).padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        MayaCard(modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(), elevated = true) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = "Maya Locked", tint = palette.primary, modifier = Modifier.size(44.dp))
                Text("Maya is Locked", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = {
                        errorMsg = null
                        if (it.length <= 6 && it.all(Char::isDigit)) pinInput = it
                    },
                    label = { Text("Enter PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().testTag("app_lock_pin_input"),
                )
                if (errorMsg != null) {
                    Text(errorMsg!!, color = palette.error, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(4.dp))
                MayaPrimaryButton(
                    text = "Unlock",
                    onClick = {
                        if (pinInput == expectedPin) {
                            onUnlocked()
                        } else {
                            errorMsg = "Incorrect PIN"
                            pinInput = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("app_lock_unlock_btn"),
                )
            }
        }
    }
}
