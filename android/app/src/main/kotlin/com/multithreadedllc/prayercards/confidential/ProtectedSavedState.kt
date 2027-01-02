package com.multithreadedllc.prayercards.confidential

import android.os.Bundle
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.SavedStateHandle
import java.io.Serializable

internal const val SavedValuesKey = "savedValues"

/**
 * All that is saved of a protected editor, or while a save or a delete runs, so that an ended process brings
 * the editor back closed, with no text of it and nothing to save twice.
 */
internal val CloseMarker: Map<String, Any?> = mapOf("isClosed" to true)

/** Saves what [values] answers when the system asks, so that no value of a form is written before that. */
internal fun SavedStateHandle.provideSavedValues(values: () -> Map<String, Any?>) {
    setSavedStateProvider(SavedValuesKey) {
        Bundle().apply { values().forEach { (key, value) -> putSerializable(key, value as Serializable?) } }
    }
}

/** What an ended process saved through [provideSavedValues], or null when it saved nothing. */
internal fun SavedStateHandle.savedValues(): Map<String, Any?>? = when (val saved = get<Any>(SavedValuesKey)) {
    is Bundle -> saved.keySet().associateWith { key -> @Suppress("DEPRECATION") saved.get(key) }
    // A JVM test has no Bundle, so it hands the map over as it is.
    is Map<*, *> -> saved.entries.associate { (key, value) -> key as String to value }
    else -> null
}

/** Whether the lock would close the editor around the caller, as its [ProtectedSavedState] answers. */
internal val LocalIsProtected = compositionLocalOf<() -> Boolean> { { false } }

/**
 * Keeps what [content] remembers as saveable, such as an open picker or what is typed in it, out of the saved
 * state while [isProtected] answers true, unless the activity only changes its configuration. A dialog is its
 * own window with its own saved state, so each window of an editor needs one, which takes the editor's answer.
 */
@Composable
internal fun ProtectedSavedState(
    isProtected: () -> Boolean = LocalIsProtected.current,
    content: @Composable () -> Unit,
) {
    val answer by rememberUpdatedState(isProtected)
    val activity by rememberUpdatedState(LocalActivity.current)
    val parent = LocalSaveableStateRegistry.current
    fun registry(restored: Map<String, List<Any?>>?) =
        SaveableStateRegistry(restored) { parent?.canBeSaved(it) != false }
    val kept = rememberSaveable(
        saver = Saver<SaveableStateRegistry, Map<String, List<Any?>>>(
            save = { if (answer() && activity?.isChangingConfigurations != true) null else it.performSave() },
            restore = ::registry,
        ),
    ) { registry(null) }
    CompositionLocalProvider(
        LocalSaveableStateRegistry provides kept,
        LocalIsProtected provides isProtected,
        content = content,
    )
}
