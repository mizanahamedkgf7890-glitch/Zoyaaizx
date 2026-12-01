package com.zoya.ai.ui

import android.accessibilityservice.AccessibilityService
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zoya.ai.model.ZoyaUiState
import com.zoya.ai.ui.theme.CobaltBlue
import com.zoya.ai.ui.theme.CyanRim
import com.zoya.ai.ui.theme.ElectricPurple
import com.zoya.ai.ui.theme.HairlineStroke
import com.zoya.ai.ui.theme.ObsidianBg
import com.zoya.ai.ui.theme.SurfaceElevated
import com.zoya.ai.ui.theme.TextPrimary
import com.zoya.ai.ui.theme.TextSecondary

@Composable
fun AppsControlsScreen(
    uiState: ZoyaUiState,
    onBackClick: () -> Unit,
    onRefreshApps: () -> Unit,
    onRequestContactsAndCallPermissions: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenCamera: () -> Unit,
    onOpenSystemSettings: () -> Unit,
    onOpenWifi: () -> Unit,
    onOpenBluetooth: () -> Unit,
    onToggleFlashlight: () -> Unit,
    onVolumeChanged: (Int) -> Unit,
    onCaptureScreenshot: () -> Unit,
    onGlobalNav: (Int, String) -> Unit,
    onLaunchApp: (String) -> Unit
) {
    val sys = uiState.system
    var appFilter by remember { mutableStateOf("") }
    val filteredApps = remember(sys.installedApps, appFilter) {
        val q = appFilter.trim()
        if (q.isEmpty()) sys.installedApps
        else sys.installedApps.filter { it.label.contains(q, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBackClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Zoya Home",
                        tint = TextPrimary
                    )
                }
                Column {
                    Text(
                        text = "Phone Controls & Apps",
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Authorized Android controls · No fake actions",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }
            IconButton(onClick = onRefreshApps) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh apps", tint = CyanRim)
            }
        }

        // Permissions & Security Status
        Surface(
            color = SurfaceElevated,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineStroke)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Permissions Status", color = CyanRim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                PermissionStatusRow("Overlay Window", sys.hasOverlayPermission, "Grant", onRequestOverlayPermission)
                PermissionStatusRow(
                    "Contacts & Calling",
                    sys.hasContactsPermission && sys.hasCallPhonePermission,
                    "Allow",
                    onRequestContactsAndCallPermissions
                )
                PermissionStatusRow(
                    "Accessibility (Screenshot / Nav)",
                    sys.isAccessibilityServiceEnabled,
                    "Settings",
                    onOpenAccessibilitySettings
                )
            }
        }

        // Hardware & System Shortcuts
        Surface(
            color = SurfaceElevated,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineStroke)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Device Controls", color = CyanRim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ControlActionButton(
                        label = if (sys.isFlashlightOn) "Torch ON" else "Torch OFF",
                        icon = if (sys.isFlashlightOn) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                        active = sys.isFlashlightOn,
                        onClick = onToggleFlashlight,
                        modifier = Modifier.weight(1f)
                    )
                    ControlActionButton(
                        label = "Camera",
                        icon = Icons.Rounded.CameraAlt,
                        active = false,
                        onClick = onOpenCamera,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ControlActionButton(
                        label = "Wi-Fi Panel",
                        icon = Icons.Rounded.Wifi,
                        active = false,
                        onClick = onOpenWifi,
                        modifier = Modifier.weight(1f)
                    )
                    ControlActionButton(
                        label = "Bluetooth",
                        icon = Icons.Rounded.Bluetooth,
                        active = false,
                        onClick = onOpenBluetooth,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ControlActionButton(
                        label = "System Settings",
                        icon = Icons.Rounded.Settings,
                        active = false,
                        onClick = onOpenSystemSettings,
                        modifier = Modifier.weight(1f)
                    )
                    ControlActionButton(
                        label = "Screenshot",
                        icon = Icons.Rounded.Screenshot,
                        active = sys.isAccessibilityServiceEnabled,
                        onClick = onCaptureScreenshot,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = CobaltBlue, modifier = Modifier.size(16.dp))
                        Text("Media Volume", color = TextPrimary, fontSize = 12.sp)
                    }
                    Text("${sys.mediaVolumePercent}%", color = CyanRim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Slider(
                    value = sys.mediaVolumePercent.toFloat(),
                    onValueChange = { onVolumeChanged(it.toInt()) },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(thumbColor = ElectricPurple, activeTrackColor = ElectricPurple)
                )

                // Accessibility Global Navigation (only executes when user enabled Accessibility)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { onGlobalNav(AccessibilityService.GLOBAL_ACTION_BACK, "Back") },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) { Text("Back", fontSize = 11.sp, color = TextPrimary) }
                    OutlinedButton(
                        onClick = { onGlobalNav(AccessibilityService.GLOBAL_ACTION_HOME, "Home") },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) { Text("Home", fontSize = 11.sp, color = TextPrimary) }
                    OutlinedButton(
                        onClick = { onGlobalNav(AccessibilityService.GLOBAL_ACTION_RECENTS, "Recents") },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) { Text("Recents", fontSize = 11.sp, color = TextPrimary) }
                }

                if (!sys.isAccessibilityServiceEnabled) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.AccessibilityNew, contentDescription = null, tint = Color(0xFFFBBF24), modifier = Modifier.size(15.dp))
                        Text(
                            text = "Enable ZOYA AI in Android Accessibility Settings to use Screenshot, Home, Back, and Recents.",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        // Installed Launcher Apps
        Surface(
            color = SurfaceElevated,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineStroke)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Apps, contentDescription = null, tint = ElectricPurple, modifier = Modifier.size(16.dp))
                        Text("Installed Apps (${filteredApps.size})", color = CyanRim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                OutlinedTextField(
                    value = appFilter,
                    onValueChange = { appFilter = it },
                    placeholder = { Text("Search installed apps...", fontSize = 12.sp, color = TextSecondary) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanRim,
                        unfocusedBorderColor = HairlineStroke,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                filteredApps.take(40).forEach { appItem ->
                    Surface(
                        onClick = { onLaunchApp(appItem.label) },
                        color = Color(0xFF161A28),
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = appItem.label,
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = appItem.packageName,
                                    color = TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(Icons.Rounded.OpenInNew, contentDescription = "Open ${appItem.label}", tint = CyanRim, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(
                text = if (granted) "Granted" else "Action needed",
                color = if (granted) Color(0xFF34D399) else Color(0xFFFBBF24),
                fontSize = 10.sp
            )
        }
        if (!granted) {
            Button(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(30.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple)
            ) {
                Text(actionLabel, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun ControlActionButton(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        color = if (active) ElectricPurple.copy(alpha = 0.35f) else Color(0xFF171B2B),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (active) CyanRim else HairlineStroke)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
