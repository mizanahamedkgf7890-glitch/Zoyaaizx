package com.zoya.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zoya.ai.model.AiProvider
import com.zoya.ai.model.ApiConnectionStatus
import com.zoya.ai.model.ApiSettingsUiState
import com.zoya.ai.model.SUPPORTED_GEMINI_MODELS
import com.zoya.ai.ui.theme.CobaltBlue
import com.zoya.ai.ui.theme.CyanRim
import com.zoya.ai.ui.theme.ElectricPurple
import com.zoya.ai.ui.theme.HairlineStroke
import com.zoya.ai.ui.theme.ObsidianBg
import com.zoya.ai.ui.theme.PlasmaViolet
import com.zoya.ai.ui.theme.SurfaceElevated
import com.zoya.ai.ui.theme.TextPrimary
import com.zoya.ai.ui.theme.TextSecondary

@Composable
fun ApiKeySettingsScreen(
    uiState: ApiSettingsUiState,
    onBackClick: () -> Unit,
    onProviderSelected: (AiProvider) -> Unit,
    onCustomEndpointChanged: (String) -> Unit,
    onSaveCustomEndpoint: () -> Unit,
    onApiKeyInputChanged: (String) -> Unit,
    onToggleRevealKey: () -> Unit,
    onPasteApiKey: (String) -> Unit,
    onSaveOrUpdateApiKey: () -> Unit,
    onDeleteApiKey: () -> Unit,
    onModelSelected: (String) -> Unit,
    onTestConnection: () -> Unit,
    onResetConfiguration: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    val config = uiState.config
    var modelDropdownExpanded by remember { mutableStateOf(false) }

    val statusColor = when (config.connectionStatus) {
        ApiConnectionStatus.CONNECTED -> Color(0xFF34D399)
        ApiConnectionStatus.FAILED -> Color(0xFFF43F5E)
        ApiConnectionStatus.TESTING -> CyanRim
        ApiConnectionStatus.SAVED_UNVERIFIED -> PlasmaViolet
        ApiConnectionStatus.NOT_CONFIGURED -> Color(0xFFFBBF24)
    }

    val neonBorder = Brush.linearGradient(
        colors = listOf(PlasmaViolet.copy(alpha = 0.55f), CobaltBlue.copy(alpha = 0.55f))
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onBackClick,
                modifier = Modifier.size(42.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to ZOYA Voice",
                    tint = TextPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "API Key Management",
                    color = TextPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Encrypted runtime Gemini & Proxy Settings",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
            Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = CyanRim,
                modifier = Modifier.size(22.dp)
            )
        }

        // API Settings Dashboard Summary Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = SurfaceElevated,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.2.dp, neonBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "API Configuration Dashboard",
                        color = CyanRim,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        color = statusColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = config.connectionStatus.label,
                            color = statusColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                DashboardMetricRow("AI Provider", config.provider.displayName)
                DashboardMetricRow(
                    "Gemini API Key",
                    if (config.hasSavedKey) config.maskedKey else "Not saved"
                )
                DashboardMetricRow("Selected Model", config.selectedModel)
                DashboardMetricRow(
                    "API Usage",
                    "${config.usageRequestCount} requests" +
                        (config.lastLatencyMs?.let { " · ${it}ms latency" } ?: "")
                )
            }
        }

        if (!uiState.statusFeedback.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = ElectricPurple.copy(alpha = 0.14f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, ElectricPurple.copy(alpha = 0.45f))
            ) {
                Text(
                    text = uiState.statusFeedback,
                    color = TextPrimary,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }

        // Section 1: AI Provider
        SettingsSectionCard(
            index = "01",
            title = "AI Provider",
            borderBrush = neonBorder
        ) {
            AiProvider.entries.forEach { provider ->
                val selected = config.provider == provider
                Surface(
                    onClick = { onProviderSelected(provider) },
                    color = if (selected) ElectricPurple.copy(alpha = 0.18f) else Color(0xFF0C0F18),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.dp,
                        if (selected) ElectricPurple.copy(alpha = 0.65f) else HairlineStroke
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = provider.displayName,
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = provider.subtitle,
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Selected provider",
                                tint = CyanRim,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (config.provider == AiProvider.CUSTOM_PROXY) {
                OutlinedTextField(
                    value = uiState.customEndpointInput,
                    onValueChange = onCustomEndpointChanged,
                    label = { Text("HTTPS Backend Proxy URL", fontSize = 12.sp) },
                    placeholder = { Text("https://api.example.com/v1/zoya/respond", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanRim,
                        unfocusedBorderColor = HairlineStroke,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedLabelColor = CyanRim,
                        unfocusedLabelColor = TextSecondary
                    )
                )
                OutlinedButton(
                    onClick = onSaveCustomEndpoint,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, CobaltBlue.copy(alpha = 0.6f))
                ) {
                    Text("Save HTTPS Proxy URL", color = TextPrimary, fontSize = 12.sp)
                }
            }
        }

        // Section 2: API Key
        SettingsSectionCard(
            index = "02",
            title = "API Key",
            borderBrush = neonBorder
        ) {
            if (config.hasSavedKey) {
                Surface(
                    color = Color(0xFF0C0F18),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineStroke)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Saved Encrypted Key",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                            Text(
                                text = config.maskedKey,
                                color = CyanRim,
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Encrypted in Keystore",
                            tint = PlasmaViolet,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            OutlinedTextField(
                value = uiState.apiKeyInput,
                onValueChange = onApiKeyInputChanged,
                label = {
                    Text(
                        text = if (config.provider == AiProvider.GOOGLE_GEMINI) {
                            "Gemini API Key"
                        } else {
                            "Proxy Bearer Token (Optional)"
                        },
                        fontSize = 12.sp
                    )
                },
                placeholder = { Text("Paste API key...", fontSize = 12.sp) },
                singleLine = true,
                visualTransformation = if (uiState.isKeyRevealed) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = onToggleRevealKey) {
                        Icon(
                            imageVector = if (uiState.isKeyRevealed) {
                                Icons.Rounded.VisibilityOff
                            } else {
                                Icons.Rounded.Visibility
                            },
                            contentDescription = if (uiState.isKeyRevealed) "Hide API Key" else "Show API Key",
                            tint = TextSecondary
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ElectricPurple,
                    unfocusedBorderColor = HairlineStroke,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedLabelColor = PlasmaViolet,
                    unfocusedLabelColor = TextSecondary
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val pasted = clipboardManager.getText()?.text.orEmpty()
                        onPasteApiKey(pasted)
                    },
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, HairlineStroke)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = null,
                        tint = CyanRim,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Paste", color = TextPrimary, fontSize = 12.sp)
                }

                Button(
                    onClick = onSaveOrUpdateApiKey,
                    modifier = Modifier.weight(1.3f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricPurple,
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        text = if (config.hasSavedKey) "Update API Key" else "Save API Key",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (config.hasSavedKey) {
                OutlinedButton(
                    onClick = onDeleteApiKey,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, Color(0xFFF43F5E).copy(alpha = 0.55f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = Color(0xFFFDA4AF),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Delete API Key", color = Color(0xFFFDA4AF), fontSize = 12.sp)
                }
            }
        }

        // Section 3: Model Selection
        SettingsSectionCard(
            index = "03",
            title = "Model Selection",
            borderBrush = neonBorder
        ) {
            val activeModel = SUPPORTED_GEMINI_MODELS.firstOrNull { it.id == config.selectedModel }
                ?: SUPPORTED_GEMINI_MODELS.first()

            Box(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    onClick = { modelDropdownExpanded = true },
                    color = Color(0xFF0C0F18),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, CobaltBlue.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeModel.label,
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${activeModel.id} · ${activeModel.tierLabel}",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = "Choose Gemini model",
                            tint = CyanRim
                        )
                    }
                }

                DropdownMenu(
                    expanded = modelDropdownExpanded,
                    onDismissRequest = { modelDropdownExpanded = false },
                    modifier = Modifier.background(SurfaceElevated)
                ) {
                    SUPPORTED_GEMINI_MODELS.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = option.label,
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "${option.id} · ${option.tierLabel}",
                                        color = TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                            },
                            onClick = {
                                modelDropdownExpanded = false
                                onModelSelected(option.id)
                            }
                        )
                    }
                }
            }
            Text(
                text = "Model updates apply immediately to voice, Hindi/English, and coding requests without rebuilding the APK.",
                color = TextSecondary,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
        }

        // Section 4: Test Connection
        SettingsSectionCard(
            index = "04",
            title = "Test Connection",
            borderBrush = neonBorder
        ) {
            Button(
                onClick = onTestConnection,
                enabled = !uiState.isTestingConnection,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CobaltBlue,
                    contentColor = Color.White
                )
            ) {
                if (uiState.isTestingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Testing HTTPS Connection...", fontSize = 13.sp)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.WifiTethering,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Test Connection", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Section 5: Connection Status
        SettingsSectionCard(
            index = "05",
            title = "Connection Status",
            borderBrush = neonBorder
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (config.connectionStatus == ApiConnectionStatus.FAILED) {
                        Icons.Rounded.ErrorOutline
                    } else {
                        Icons.Rounded.CheckCircle
                    },
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = config.connectionStatus.label,
                    color = statusColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = config.connectionMessage,
                color = TextPrimary,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
            Text(
                text = "Last checked: ${config.lastTestedAt}",
                color = TextSecondary,
                fontSize = 11.sp
            )
        }

        // Section 6: API Security
        SettingsSectionCard(
            index = "06",
            title = "API Security",
            borderBrush = neonBorder
        ) {
            SecurityBullet("Android Keystore AES-256-GCM hardware-backed local encryption.")
            SecurityBullet("Strict HTTPS transport; insecure HTTP endpoints are rejected.")
            SecurityBullet("Zero API keys embedded in APK BuildConfig, assets, or GitHub commits.")
            SecurityBullet("Keys remain masked in Settings and redacted from logs and error reports.")
        }

        // Section 7: Reset Configuration
        SettingsSectionCard(
            index = "07",
            title = "Reset Configuration",
            borderBrush = neonBorder
        ) {
            OutlinedButton(
                onClick = onResetConfiguration,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, Color(0xFFF43F5E).copy(alpha = 0.5f))
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = Color(0xFFFDA4AF),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text("Reset Configuration", color = Color(0xFFFDA4AF), fontSize = 12.sp)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun SettingsSectionCard(
    index: String,
    title: String,
    borderBrush: Brush,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SurfaceElevated,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, borderBrush)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = index,
                    color = PlasmaViolet,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = title,
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            content()
        }
    }
}

@Composable
private fun DashboardMetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = TextSecondary, fontSize = 12.sp)
        Text(
            text = value,
            color = TextPrimary,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SecurityBullet(text: String) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Security,
            contentDescription = null,
            tint = CyanRim,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(14.dp)
        )
        Text(
            text = text,
            color = TextSecondary,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
    }
}
