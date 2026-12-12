package com.oprawa.twitchhome.ui

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Shared with the example chat timer so static mode stops every part of the preview. */
@Composable
internal fun rememberPreviewMotionEnabled(animationsEnabled: Boolean): Boolean {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    var resumed by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var shown by remember(view) { mutableStateOf(view.isAttachedToWindow && view.isShown && view.hasWindowFocus()) }
    fun readScale() = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f)
    var durationScale by remember(context) { mutableFloatStateOf(readScale()) }

    DisposableEffect(owner, view, context) {
        val lifecycleObserver = LifecycleEventObserver { _, _ ->
            resumed = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        fun updateShown() { shown = view.isAttachedToWindow && view.isShown && view.hasWindowFocus() }
        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { updateShown() }
        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { updateShown() }
        val tree = view.viewTreeObserver
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = updateShown()
            override fun onViewDetachedFromWindow(v: View) { shown = false }
        }
        val scaleObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { durationScale = readScale() }
        }
        owner.lifecycle.addObserver(lifecycleObserver)
        tree.addOnGlobalLayoutListener(layoutListener)
        tree.addOnWindowFocusChangeListener(focusListener)
        view.addOnAttachStateChangeListener(attachListener)
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, scaleObserver,
        )
        updateShown()
        durationScale = readScale()
        onDispose {
            owner.lifecycle.removeObserver(lifecycleObserver)
            if (tree.isAlive) {
                tree.removeOnGlobalLayoutListener(layoutListener)
                tree.removeOnWindowFocusChangeListener(focusListener)
            }
            view.removeOnAttachStateChangeListener(attachListener)
            context.contentResolver.unregisterContentObserver(scaleObserver)
        }
    }
    return PreviewMotion.canRun(animationsEnabled, resumed, shown, durationScale)
}
