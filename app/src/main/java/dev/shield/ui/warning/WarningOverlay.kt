package dev.shield.ui.warning

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.shield.core.filter.SiteWarnings
import dev.shield.data.Settings
import dev.shield.ui.theme.ShieldTheme

/**
 * Full-screen warning window above every app (TYPE_APPLICATION_OVERLAY), so it appears on top of
 * whatever browser asked for the site. Needs "Über anderen Apps einblenden"; main thread only.
 */
class WarningOverlay(private val context: Context) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private var root: View? = null
    private var owner: OverlayOwner? = null

    @MainThread
    fun show(shown: SiteWarnings.Shown, settings: Settings, onBack: () -> Unit, onOpenAnyway: (Boolean) -> Unit) {
        hide()
        val owner = OverlayOwner().also { it.start() }
        val compose = ComposeView(context).apply {
            setContent {
                ShieldTheme(dynamicColor = settings.dynamicColor, style = settings.uiStyle) {
                    WarningScreen(shown, onBack, onOpenAnyway)
                }
            }
        }
        val frame = BackFrame(context, onBack).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            addView(compose)
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // focusable on purpose: the back key and TalkBack go to the warning, not to the page behind it
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { title = "Shield – Warnung" }
        try {
            wm.addView(frame, lp)
        } catch (e: RuntimeException) {
            owner.stop()
            throw e
        }
        root = frame
        this.owner = owner
    }

    @MainThread
    fun hide() {
        root?.let { if (it.isAttachedToWindow) wm.removeViewImmediate(it) }
        owner?.stop()
        root = null
        owner = null
    }

    /** Compose needs a lifecycle and a saved-state owner; an overlay window has no activity. */
    private class OverlayOwner : SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

        fun start() {
            saved.performAttach()
            saved.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun stop() {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }

    /** Back = "Zurück in Sicherheit": key event (older Android) and predictive back (Android 13+). */
    private class BackFrame(context: Context, private val onBack: () -> Unit) : FrameLayout(context) {
        private var callback: Any? = null

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) onBack()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) callback = Back33.register(this, onBack)
        }

        override fun onDetachedFromWindow() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) callback?.let { Back33.unregister(this, it) }
            callback = null
            super.onDetachedFromWindow()
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private object Back33 {
        fun register(view: View, onBack: () -> Unit): Any? {
            val cb = OnBackInvokedCallback { onBack() }
            val dispatcher = view.findOnBackInvokedDispatcher() ?: return null
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
            return cb
        }

        fun unregister(view: View, cb: Any) {
            view.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(cb as OnBackInvokedCallback)
        }
    }
}
