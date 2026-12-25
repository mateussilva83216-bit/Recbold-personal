package com.recbolt.screenrecorder.service

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.recbolt.screenrecorder.data.repository.SettingsRepository
import com.recbolt.screenrecorder.ui.bubble.BubbleAction
import com.recbolt.screenrecorder.ui.bubble.FloatingBubble
import com.recbolt.screenrecorder.ui.bubble.FloatingBubbleV2
import com.recbolt.screenrecorder.ui.theme.RecBoltScreenRecorderTheme
import com.recbolt.screenrecorder.util.Constants
import com.recbolt.screenrecorder.util.RecordingState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.math.roundToInt

private class ServiceLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry
    fun handleLifecycleEvent(event: Lifecycle.Event) { lifecycleRegistry.handleLifecycleEvent(event) }
    fun performRestore(savedState: Bundle?) { savedStateRegistryController.performRestore(savedState) }
}

class FloatingBubbleManager(private val service: RecordingService) {

    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var bubbleView: ComposeView? = null
    private var bubbleLifecycleOwner: ServiceLifecycleOwner? = null
    private val settingsRepository = SettingsRepository(service)

    private val bubbleLayoutParams: WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 16
            y = 500
        }

    fun show() {
        if (bubbleView != null) return

        val bubbleStyle = runBlocking { settingsRepository.settingsFlow.first().bubbleStyle }

        bubbleLifecycleOwner = ServiceLifecycleOwner()
        bubbleView = ComposeView(service).apply {
            setViewTreeLifecycleOwner(bubbleLifecycleOwner)
            setViewTreeSavedStateRegistryOwner(bubbleLifecycleOwner)
            setViewTreeViewModelStoreOwner(bubbleLifecycleOwner)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                RecBoltScreenRecorderTheme {
                    val isPaused by RecordingState.isPaused.collectAsState()

                    if (bubbleStyle == "Enhanced") {
                        FloatingBubbleV2(
                            onDrag = { dragAmount ->
                                bubbleLayoutParams.x += dragAmount.x.roundToInt()
                                bubbleLayoutParams.y += dragAmount.y.roundToInt()
                                windowManager.updateViewLayout(bubbleView, bubbleLayoutParams)
                            },
                            onAction = { sendServiceIntent(it) }
                        )
                    } else {
                        FloatingBubble(
                            isRecordingPaused = isPaused,
                            onDrag = { dragAmount ->
                                bubbleLayoutParams.x += dragAmount.x.roundToInt()
                                bubbleLayoutParams.y += dragAmount.y.roundToInt()
                                windowManager.updateViewLayout(bubbleView, bubbleLayoutParams)
                            },
                            onAction = { sendServiceIntent(it) }
                        )
                    }
                }
            }
        }

        bubbleLifecycleOwner?.performRestore(null)
        bubbleLifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        bubbleLifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_START)
        bubbleLifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        windowManager.addView(bubbleView, bubbleLayoutParams)
    }

    fun hide() {
        bubbleView?.let {
            if (it.isAttachedToWindow) windowManager.removeView(it)
            bubbleLifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            bubbleLifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            bubbleLifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            bubbleLifecycleOwner = null
            bubbleView = null
        }
    }

    private fun sendServiceIntent(action: BubbleAction) {
        val intent = Intent(service, RecordingService::class.java).apply {
            this.action = when (action) {
                BubbleAction.PAUSE -> Constants.ACTION_PAUSE_RECORDING
                BubbleAction.RESUME -> Constants.ACTION_RESUME_RECORDING
                BubbleAction.STOP -> Constants.ACTION_STOP_RECORDING
                BubbleAction.RESTART_AUDIO -> Constants.ACTION_RESTART_AUDIO
                BubbleAction.CYCLE_AUDIO_SOURCE -> Constants.ACTION_CYCLE_AUDIO_SOURCE
                BubbleAction.TOGGLE_CHANNELS -> Constants.ACTION_TOGGLE_AUDIO_CHANNELS
                BubbleAction.TOGGLE_SAMPLE_RATE -> Constants.ACTION_TOGGLE_SAMPLE_RATE
                BubbleAction.SAVE_MEMORY -> Constants.ACTION_SAVE_MEMORY
            }
        }
        service.startService(intent)
    }
}