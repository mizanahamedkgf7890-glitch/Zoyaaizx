package com.zoya.ai.service

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.zoya.ai.controller.ZoyaAssistantController
import com.zoya.ai.model.ZoyaState
import com.zoya.ai.ui.components.ZoyaOrbCanvas
import com.zoya.ai.ui.theme.CyanRim
import com.zoya.ai.ui.theme.ElectricPurple
import com.zoya.ai.ui.theme.ZoyaTheme
import kotlin.math.roundToInt

/**
 * Floating draggable ZOYA AI overlay service built with WindowManager + TYPE_APPLICATION_OVERLAY
 * and Jetpack Compose. Displays the animated anime portrait with zero circular frames or rings.
 */
class FloatingZoyaService : Service() {

    private lateinit var controller: ZoyaAssistantController
    private var windowManager: WindowManager? = null
    private var overlayView: ComposeView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private val lifecycleOwner = OverlayLifecycleOwner()

    override fun onCreate() {
        super.onCreate()
        controller = ZoyaAssistantController.getInstance(application)
        lifecycleOwner.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as? WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            controller.updateFloatingOverlayState(active = false)
            stopSelf()
            return START_NOT_STICKY
        }

        if (overlayView == null) {
            attachFloatingWindow()
        }
        controller.updateFloatingOverlayState(active = true)
        return START_STICKY
    }

    private fun attachFloatingWindow() {
        val wm = windowManager ?: return
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 32
            y = 180
        }
        layoutParams = params

        val composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                ZoyaTheme {
                    FloatingZoyaOverlayCard(
                        controller = controller,
                        onDragDelta = { dx, dy ->
                            val lp = this@FloatingZoyaService.layoutParams ?: return@FloatingZoyaOverlayCard
                            lp.x += dx.roundToInt()
                            lp.y += dy.roundToInt()
                            try {
                                wm.updateViewLayout(this@apply, lp)
                            } catch (_: Exception) {
                            }
                        },
                        onMicTap = {
                            val hasMic = ContextCompat.checkSelfPermission(
                                this@FloatingZoyaService,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            controller.onMicClicked(
                                hasAudioPermission = hasMic,
                                requestPermission = { controller.openMainAppFromOverlay() }
                            )
                        },
                        onOpenHome = {
                            controller.openMainAppFromOverlay()
                        },
                        onCloseOverlay = {
                            controller.updateFloatingOverlayState(active = false)
                            stopSelf()
                        }
                    )
                }
            }
        }

        lifecycleOwner.onStart()
        wm.addView(composeView, params)
        overlayView = composeView
    }

    override fun onDestroy() {
        overlayView?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null
        layoutParams = null
        lifecycleOwner.onStop()
        lifecycleOwner.onDestroy()
        controller.updateFloatingOverlayState(active = false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

@Composable
private fun FloatingZoyaOverlayCard(
    controller: ZoyaAssistantController,
    onDragDelta: (Float, Float) -> Unit,
    onMicTap: () -> Unit,
    onOpenHome: () -> Unit,
    onCloseOverlay: () -> Unit
) {
    val uiState by controller.uiState.collectAsState()
    val isMinimized = uiState.system.isFloatingMinimized

    if (isMinimized) {
        Surface(
            modifier = Modifier
                .width(104.dp)
                .height(146.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDragDelta(dragAmount.x, dragAmount.y)
                    }
                },
            shape = RoundedCornerShape(18.dp),
            color = Color(0xCC090B14),
            border = BorderStroke(
                width = 1.2.dp,
                color = if (uiState.state == ZoyaState.LISTENING) CyanRim else Color.White.copy(alpha = 0.28f)
            )
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                ZoyaOrbCanvas(
                    state = uiState.state,
                    audioLevel = uiState.audioLevel,
                    isWakeGreeting = uiState.isWakeGreeting,
                    expression = uiState.expression,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onMicTap() }
                )

                // Subtle top-right maximize & bottom status indicator
                IconButton(
                    onClick = { controller.toggleFloatingMinimized() },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(3.dp)
                        .size(24.dp)
                        .background(Color(0x88070912), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = "Maximize floating assistant",
                        tint = Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xCC060810))
                            )
                        )
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = when (uiState.state) {
                            ZoyaState.LISTENING -> "Listening"
                            ZoyaState.THINKING -> "Thinking"
                            ZoyaState.SPEAKING -> "Speaking"
                            else -> "Tap Zoya"
                        },
                        color = if (uiState.state == ZoyaState.LISTENING) CyanRim else Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
        return
    }

    Surface(
        modifier = Modifier
            .width(246.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDragDelta(dragAmount.x, dragAmount.y)
                }
            },
        shape = RoundedCornerShape(20.dp),
        color = Color(0xD6080A12),
        border = BorderStroke(
            width = 1.dp,
            color = if (uiState.state == ZoyaState.LISTENING) CyanRim.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.22f)
        )
    ) {
        Column {
            // Animated Zoya Portrait Stage (rectangular, zero circular frame/rings)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
            ) {
                ZoyaOrbCanvas(
                    state = uiState.state,
                    audioLevel = uiState.audioLevel,
                    isWakeGreeting = uiState.isWakeGreeting,
                    expression = uiState.expression,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                        .clickable { onMicTap() }
                )

                // Top transparent control strip (Mic status dot + Minimize, Home, Close)
                val micDotColor = when {
                    uiState.state == ZoyaState.LISTENING -> Color(0xFF38BDF8)
                    uiState.system.isWakeServiceRunning -> Color(0xFF34D399)
                    uiState.state == ZoyaState.SPEAKING -> Color(0xFFC084FC)
                    else -> Color(0xFF94A3B8)
                }
                val micBadgeLabel = when {
                    uiState.state == ZoyaState.LISTENING -> "MIC ON"
                    uiState.state == ZoyaState.THINKING -> "THINKING"
                    uiState.state == ZoyaState.SPEAKING -> "SPEAKING"
                    uiState.system.isWakeServiceRunning -> "WAKE READY"
                    else -> "IDLE"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0x99060810), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(micDotColor, CircleShape)
                        )
                        Text(
                            text = "ZOYA · $micBadgeLabel",
                            color = Color.White,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = { controller.toggleFloatingMinimized() },
                            modifier = Modifier
                                .size(24.dp)
                                .background(Color(0x66090B14), CircleShape)
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Minimize", tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                        IconButton(
                            onClick = onOpenHome,
                            modifier = Modifier
                                .size(24.dp)
                                .background(Color(0x66090B14), CircleShape)
                        ) {
                            Icon(Icons.Rounded.Home, contentDescription = "Open Home", tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                        IconButton(
                            onClick = onCloseOverlay,
                            modifier = Modifier
                                .size(24.dp)
                                .background(Color(0x66090B14), CircleShape)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close overlay", tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = uiState.assistantReply,
                    color = Color.White,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )

                val pendingCall = uiState.pendingCall
                if (pendingCall?.selectedContact != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { controller.confirmPendingCall() },
                            modifier = Modifier.weight(1f).height(30.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
                        ) {
                            Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Call", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { controller.cancelPendingCall() },
                            modifier = Modifier.weight(1f).height(30.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text("Cancel", fontSize = 11.sp, color = Color.White)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = uiState.statusDetail,
                        color = CyanRim,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    if (uiState.system.isWakeServiceRunning || uiState.state == ZoyaState.LISTENING) {
                        OutlinedButton(
                            onClick = {
                                if (uiState.state == ZoyaState.LISTENING) {
                                    controller.stopActiveListeningOnly()
                                } else {
                                    controller.disableWakeWordCompletely()
                                }
                            },
                            modifier = Modifier.height(28.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = if (uiState.state == ZoyaState.LISTENING) "Stop" else "Mute",
                                fontSize = 10.sp,
                                color = Color(0xFFFDA4AF)
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    Surface(
                        onClick = {
                            if (uiState.state == ZoyaState.SPEAKING) controller.stopPlayback()
                            else onMicTap()
                        },
                        shape = CircleShape,
                        color = when (uiState.state) {
                            ZoyaState.LISTENING -> Color(0xCC0284C7)
                            ZoyaState.SPEAKING -> Color(0xCC7C3AED)
                            else -> ElectricPurple
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = when (uiState.state) {
                                    ZoyaState.LISTENING -> Icons.Rounded.GraphicEq
                                    ZoyaState.SPEAKING -> Icons.Rounded.Stop
                                    else -> Icons.Rounded.Mic
                                },
                                contentDescription = "Talk to Zoya",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
