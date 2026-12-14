package com.alad.app.core.service

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.alad.app.R
import com.alad.app.data.repository.DubbingSessionRepository
import com.alad.app.ui.theme.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class OverlayWidgetService : LifecycleService() {

    companion object {
        val isWidgetActive = MutableStateFlow(false)
    }

    private lateinit var windowManager: WindowManager
    private lateinit var controllerComposeView: ComposeView
    private lateinit var subtitleComposeView: ComposeView

    private var controllerParams: WindowManager.LayoutParams? = null
    private var subtitleParams: WindowManager.LayoutParams? = null
    private var isSubtitleViewAttached = false

    private val savedStateRegistryOwner by lazy { ServiceSavedStateRegistryOwner(this) }
    private val viewModelStoreOwner by lazy { ServiceViewModelStoreOwner() }

    override fun onCreate() {
        super.onCreate()
        isWidgetActive.value = true
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        // 1. Controller Pill Window Params (Top-left draggable)
        controllerParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 220
        }

        // 2. Subtitle Window Params: persisted, user-resizable rectangle.
        val density = resources.displayMetrics.density
        val geometry = getSharedPreferences("subtitle_overlay_geometry", Context.MODE_PRIVATE)
        val savedWidth = geometry.getInt("width", (300 * density).toInt())
        val savedHeight = geometry.getInt("height", (100 * density).toInt())
        subtitleParams = WindowManager.LayoutParams(
            savedWidth.coerceAtLeast((120 * density).toInt()),
            savedHeight.coerceAtLeast((44 * density).toInt()),
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = geometry.getInt("x", (24 * density).toInt()).coerceAtLeast(0)
            y = geometry.getInt("y", (300 * density).toInt()).coerceAtLeast(0)
        }

        // Setup Controller ComposeView
        controllerComposeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                ALADTheme {
                    FloatingControllerCapsule(
                        onDrag = { dx, dy ->
                            controllerParams?.let { p ->
                                p.x = (p.x + dx.toInt()).coerceAtLeast(0)
                                p.y = (p.y + dy.toInt()).coerceAtLeast(0)
                                windowManager.updateViewLayout(controllerComposeView, p)
                            }
                        },
                        onClose = { stopSelf() },
                        onToggle = { isCurrentlyRunning ->
                            if (isCurrentlyRunning) {
                                val intent = Intent(this@OverlayWidgetService, AudioDubbingForegroundService::class.java).apply {
                                    action = AudioDubbingForegroundService.ACTION_STOP
                                }
                                startService(intent)
                            } else {
                                val intent = Intent(this@OverlayWidgetService, com.alad.app.TransparentCaptureActivity::class.java).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                startActivity(intent)
                            }
                        }
                    )
                }
            }
        }
        controllerComposeView.setViewTreeLifecycleOwner(this)
        controllerComposeView.setViewTreeSavedStateRegistryOwner(savedStateRegistryOwner)
        controllerComposeView.setViewTreeViewModelStoreOwner(viewModelStoreOwner)

        // Setup Subtitle ComposeView
        subtitleComposeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            visibility = View.GONE
            setContent {
                ALADTheme {
                    FloatingCinemaSubtitles(
                        onDrag = { dx, dy ->
                            subtitleParams?.let { p ->
                                p.x = (p.x + dx.toInt()).coerceAtLeast(0)
                                p.y = (p.y + dy.toInt()).coerceAtLeast(0)
                                saveSubtitleGeometry(p)
                                windowManager.updateViewLayout(subtitleComposeView, p)
                            }
                        },
                        onResize = { dx, dy, left, top, right, bottom ->
                            subtitleParams?.let { p ->
                                val densityNow = resources.displayMetrics.density
                                val minW = (120 * densityNow).toInt()
                                val minH = (44 * densityNow).toInt()
                                val newW = (p.width + if (left) -dx.toInt() else if (right) dx.toInt() else 0).coerceIn(minW, (resources.displayMetrics.widthPixels * 0.96f).toInt())
                                val newH = (p.height + if (top) -dy.toInt() else if (bottom) dy.toInt() else 0).coerceIn(minH, (resources.displayMetrics.heightPixels * 0.75f).toInt())
                                if (left) p.x = (p.x + p.width - newW).coerceAtLeast(0)
                                if (top) p.y = (p.y + p.height - newH).coerceAtLeast(0)
                                p.width = newW
                                p.height = newH
                                saveSubtitleGeometry(p)
                                windowManager.updateViewLayout(subtitleComposeView, p)
                            }
                        },
                        onDismiss = {
                            DubbingSessionRepository.setSubtitleOverlayVisibility(false)
                        }
                    )
                }
            }
        }
        subtitleComposeView.setViewTreeLifecycleOwner(this)
        subtitleComposeView.setViewTreeSavedStateRegistryOwner(savedStateRegistryOwner)
        subtitleComposeView.setViewTreeViewModelStoreOwner(viewModelStoreOwner)

        // Attach controller and subtitle view to WindowManager
        windowManager.addView(controllerComposeView, controllerParams)
        try {
            windowManager.addView(subtitleComposeView, subtitleParams)
            isSubtitleViewAttached = true
        } catch (e: Exception) {
            android.util.Log.e("OverlayWidgetService", "Error initially attaching subtitle view", e)
        }

        // Dynamically toggle subtitle visibility and touchability based on session state
        lifecycleScope.launch {
            combine(
                DubbingSessionRepository.isDubbingRunning,
                DubbingSessionRepository.isSubtitleOverlayVisible
            ) { isRunning, isVisible ->
                isRunning && isVisible
            }.collect { shouldShowSubtitles ->
                if (!isSubtitleViewAttached) return@collect
                subtitleParams?.let { params ->
                    if (shouldShowSubtitles) {
                        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        subtitleComposeView.visibility = View.VISIBLE
                    } else {
                        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        subtitleComposeView.visibility = View.GONE
                    }
                    try {
                        windowManager.updateViewLayout(subtitleComposeView, params)
                    } catch (e: Exception) {
                        android.util.Log.e("OverlayWidgetService", "Error updating subtitle layout", e)
                    }
                }
            }
        }
    }

    private fun saveSubtitleGeometry(params: WindowManager.LayoutParams) {
        getSharedPreferences("subtitle_overlay_geometry", Context.MODE_PRIVATE).edit()
            .putInt("x", params.x).putInt("y", params.y)
            .putInt("width", params.width).putInt("height", params.height).apply()
    }

    override fun onDestroy() {
        super.onDestroy()
        isWidgetActive.value = false
        if (::controllerComposeView.isInitialized) {
            try { windowManager.removeView(controllerComposeView) } catch (_: Exception) {}
        }
        if (isSubtitleViewAttached && ::subtitleComposeView.isInitialized) {
            try { windowManager.removeView(subtitleComposeView) } catch (_: Exception) {}
            isSubtitleViewAttached = false
        }
    }
}

@Composable
fun FloatingControllerCapsule(
    onDrag: (Float, Float) -> Unit,
    onClose: () -> Unit,
    onToggle: (Boolean) -> Unit
) {
    val isRunning by DubbingSessionRepository.isDubbingRunning.collectAsState()
    val isSubtitleVisible by DubbingSessionRepository.isSubtitleOverlayVisible.collectAsState()
    val amplitude by DubbingSessionRepository.audioAmplitude.collectAsState()

    val haptic = LocalHapticFeedback.current

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isRunning) 1.25f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    Row(
        modifier = Modifier
            .wrapContentSize()
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xEE090E1A),
                        Color(0xF504060C)
                    )
                )
            )
            .border(
                BorderStroke(
                    1.dp,
                    if (isRunning) {
                        Brush.linearGradient(listOf(NeonRose, NeonCoral))
                    } else {
                        Brush.linearGradient(listOf(NeonCyan.copy(alpha = 0.6f), NeonBlue.copy(alpha = 0.3f)))
                    }
                ),
                shape = CircleShape
            )
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 1. Play / Stop Button with Pulsing Halo
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(34.dp)
        ) {
            if (isRunning) {
                Box(
                    modifier = Modifier
                        .size((32 * pulseScale).dp)
                        .clip(CircleShape)
                        .background(NeonCoral.copy(alpha = 0.25f))
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            if (isRunning) listOf(NeonRose, NeonCoral) else listOf(NeonCyan, NeonBlue)
                        )
                    )
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggle(isRunning)
                    }
            ) {
                if (isRunning) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(Color.White, shape = RoundedCornerShape(2.dp))
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Start Dubbing",
                        tint = Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }

        // 2. If Running: Live Equalizer + Subtitle Toggle
        if (isRunning) {
            Spacer(modifier = Modifier.width(5.dp))

            // 3-Bar Dynamic Equalizer
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                modifier = Modifier.padding(horizontal = 2.dp)
            ) {
                val ampFactor = (amplitude * 1.5f).coerceIn(0.2f, 1f)
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .height((6 + 10 * ampFactor * pulseScale).dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(NeonCyan)
                )
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .height((8 + 12 * ampFactor * (2f - pulseScale)).dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(NeonPurple)
                )
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .height((5 + 8 * ampFactor * pulseScale).dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(NeonCyan)
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Quick Mute Toggle Button
            val isDubbingMuted by DubbingSessionRepository.isDubbingMuted.collectAsState()
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(
                        if (isDubbingMuted) NeonCoral.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.08f)
                    )
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        DubbingSessionRepository.toggleDubbingMute()
                    }
            ) {
                Icon(
                    imageVector = if (isDubbingMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = "Toggle Mute",
                    tint = if (isDubbingMuted) NeonCoral else Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(14.dp)
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Subtitle Quick Toggle Button
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSubtitleVisible) NeonCyan.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.08f)
                    )
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        DubbingSessionRepository.toggleSubtitleOverlayVisibility()
                    }
            ) {
                Icon(
                    imageVector = if (isSubtitleVisible) Icons.Default.Subtitles else Icons.Default.VisibilityOff,
                    contentDescription = "Toggle Subtitles",
                    tint = if (isSubtitleVisible) NeonCyan else Color.White.copy(alpha = 0.5f),
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(4.dp))

        // 3. Compact Close 'X' Button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f))
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClose()
                }
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Close Widget",
                tint = Color.White.copy(alpha = 0.75f),
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
fun FloatingCinemaSubtitles(
    onDrag: (Float, Float) -> Unit,
    onResize: (Float, Float, Boolean, Boolean, Boolean, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val liveSubtitleText by DubbingSessionRepository.liveSubtitleText.collectAsState()
    val liveSourceSubtitleText by DubbingSessionRepository.liveSourceSubtitleText.collectAsState()
    val backgroundTransparency by DubbingSessionRepository.backgroundTransparency.collectAsState()
    val subtitleFontSize by DubbingSessionRepository.subtitleFontSize.collectAsState()
    val subtitleTextAlpha by DubbingSessionRepository.subtitleTextAlpha.collectAsState()
    val subtitleDisplayMode by DubbingSessionRepository.subtitleDisplayMode.collectAsState()

    val showSource = subtitleDisplayMode == "SOURCE" || subtitleDisplayMode == "BOTH"
    val showTranslation = subtitleDisplayMode == "TRANSLATION" || subtitleDisplayMode == "BOTH"
    val scrollState = rememberScrollState()

    LaunchedEffect(liveSubtitleText, liveSourceSubtitleText) {
        withFrameNanos { }
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    // Resize only from invisible edge zones. The only visible control is the
    // bottom-center grip, which moves the whole subtitle window.
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                var resizeLeft = false
                var resizeTop = false
                var resizeRight = false
                var resizeBottom = false
                detectDragGestures(
                    onDragStart = { start ->
                        val edge = 28.dp.toPx()
                        resizeLeft = start.x <= edge
                        resizeRight = start.x >= size.width - edge
                        resizeTop = start.y <= edge
                        val isCenterGripZone = kotlin.math.abs(start.x - size.width / 2f) <= 38.dp.toPx()
                        resizeBottom = start.y >= size.height - edge && !isCenterGripZone
                    },
                    onDrag = { change, dragAmount ->
                        if (resizeLeft || resizeTop || resizeRight || resizeBottom) {
                            change.consume()
                            onResize(
                                dragAmount.x, dragAmount.y,
                                resizeLeft, resizeTop, resizeRight, resizeBottom
                            )
                        }
                    },
                    onDragEnd = {
                        resizeLeft = false
                        resizeTop = false
                        resizeRight = false
                        resizeBottom = false
                    },
                    onDragCancel = {
                        resizeLeft = false
                        resizeTop = false
                        resizeRight = false
                        resizeBottom = false
                    }
                )
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .background(Color(0xFF080D1A).copy(alpha = 1f - (backgroundTransparency / 100f)))
                .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (showSource && liveSourceSubtitleText.isNotEmpty()) {
                Text(
                    text = liveSourceSubtitleText,
                    color = Color.White.copy(alpha = subtitleTextAlpha),
                    fontSize = (subtitleFontSize - 2f).coerceAtLeast(8f).sp,
                    lineHeight = (subtitleFontSize + 3f).sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = Int.MAX_VALUE,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (showTranslation && liveSubtitleText.isNotEmpty()) {
                Text(
                    text = liveSubtitleText,
                    color = Color.White.copy(alpha = subtitleTextAlpha),
                    fontSize = subtitleFontSize.sp,
                    lineHeight = (subtitleFontSize + 5f).sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = Int.MAX_VALUE,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Always-visible single drag grip. No edit button or resize handles.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .width(76.dp)
                .height(24.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.x, dragAmount.y)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(50.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.98f))
                    .border(1.dp, Color(0xFF172033), RoundedCornerShape(50))
            )
        }
    }
}
