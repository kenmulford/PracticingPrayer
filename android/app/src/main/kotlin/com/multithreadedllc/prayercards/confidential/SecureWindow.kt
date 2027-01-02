package com.multithreadedllc.prayercards.confidential

import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.lifecycleScope
import com.multithreadedllc.prayercards.AppServices
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Whether the windows must be secure, which blanks screenshots and the recent apps picture. It is
 * true in every phase but Open, and in Open until [hasProtectedCards] has answered. That is asked
 * again after each of [commits], which gives those of the database that is open now, and after each
 * rise of [generation].
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun secureWindowState(
    phase: Flow<AppServices.Phase>,
    generation: Flow<Int>,
    commits: () -> Flow<Long>,
    hasProtectedCards: () -> Boolean,
    scope: CoroutineScope,
    ioDispatcher: CoroutineDispatcher,
): StateFlow<Boolean> = phase
    .flatMapLatest { current ->
        if (current == AppServices.Phase.Open) {
            generation.flatMapLatest { commits() }.mapLatest {
                try {
                    withContext(ioDispatcher) { hasProtectedCards() }
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    true
                }
            }
        } else {
            flowOf(true)
        }
    }
    .stateIn(scope, SharingStarted.Eagerly, initialValue = true)

/** The main window's secure value, provided around all of [setSecureContent]'s content. */
internal val LocalSecureWindow = staticCompositionLocalOf { false }

/**
 * Sets [content] in a window that is secure while [secureWindow] is true, from its first frame. Every
 * dialog, sheet and menu of [content] follows that window, but for the passphrase dialog, whose window
 * is always secure.
 */
internal fun ComponentActivity.setSecureContent(secureWindow: StateFlow<Boolean>, content: @Composable () -> Unit) {
    var isSecure by mutableStateOf(secureWindow.value)
    window.setSecure(isSecure)
    // Not paused while the activity is stopped, so that the recent apps picture never keeps an old flag.
    lifecycleScope.launch {
        secureWindow.collect {
            window.setSecure(it)
            // After the window, whose flag each dialog and sheet reads again as it recomposes. A static
            // local, so that its change recomposes all of them and keeps what they remember.
            isSecure = it
        }
    }
    setContent { CompositionLocalProvider(LocalSecureWindow provides isSecure, content = content) }
}

private fun Window.setSecure(isSecure: Boolean) {
    if (isSecure) {
        addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    } else {
        clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}

/**
 * Keeps a menu's window as secure as the main one. A menu reads its parent's flag only as it opens,
 * so call this in the content of every `DropdownMenu` and `ExposedDropdownMenu`. `FoldDropdownMenu` and
 * `FoldExposedDropdownMenu` call it for theirs.
 */
@Composable
internal fun SecureMenuWindow() {
    val isSecure = LocalSecureWindow.current
    val view = LocalView.current
    SideEffect {
        val root = view.rootView
        val params = root.layoutParams as? WindowManager.LayoutParams ?: return@SideEffect
        val flags = if (isSecure) {
            params.flags or WindowManager.LayoutParams.FLAG_SECURE
        } else {
            params.flags and WindowManager.LayoutParams.FLAG_SECURE.inv()
        }
        if (flags == params.flags) return@SideEffect
        params.flags = flags
        view.context.getSystemService(WindowManager::class.java).updateViewLayout(root, params)
    }
}
