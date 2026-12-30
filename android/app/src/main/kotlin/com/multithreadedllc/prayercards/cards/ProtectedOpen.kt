package com.multithreadedllc.prayercards.cards

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The unlock that a tap on a protected row asks for, and the row to open once it passes. */
internal class ProtectedOpen(private val session: ConfidentialSession, private val scope: CoroutineScope) {
    private val mutableId = MutableStateFlow<Long?>(null)

    /** State and not an event, so that an activity recreated under the prompt still opens the row. */
    val id: StateFlow<Long?> = mutableId.asStateFlow()

    private var isAsking = false

    /** A tap while the prompt is up is ignored, or one success would open two pages. */
    fun ask(id: Long, @StringRes reason: Int) {
        if (isAsking) return
        isAsking = true
        scope.launch {
            try {
                if (session.authenticate(reason)) mutableId.value = id
            } finally {
                isAsking = false
            }
        }
    }

    fun opened() {
        mutableId.value = null
    }
}

@Composable
internal fun OpenWhenUnlocked(protectedOpen: ProtectedOpen, open: (id: Long) -> Unit) {
    val id by protectedOpen.id.collectAsStateWithLifecycle()
    LaunchedEffect(id) {
        id?.let {
            protectedOpen.opened()
            open(it)
        }
    }
}
