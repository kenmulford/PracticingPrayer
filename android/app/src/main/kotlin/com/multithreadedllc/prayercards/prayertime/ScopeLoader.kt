package com.multithreadedllc.prayercards.prayertime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** What a Choose screen has of its options. */
internal sealed interface ScopeLoad<out T> {
    data object Loading : ScopeLoad<Nothing>

    data class Loaded<T>(val value: T) : ScopeLoad<T>

    data class Failed(val message: String?) : ScopeLoad<Nothing>
}

/** Loads the options of a Choose screen. [state] keeps what it last had until the next load ends. */
internal class ScopeLoader<T> {
    var state by mutableStateOf<ScopeLoad<T>>(ScopeLoad.Loading)
        private set

    /** Runs [work], which blocks, on [dispatcher]. A load that was canceled changes nothing. */
    suspend fun load(dispatcher: CoroutineDispatcher, work: () -> T) {
        state = try {
            ScopeLoad.Loaded(withContext(dispatcher) { work() })
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // A read that a newer one replaced can still fail, and its failure says nothing now.
            currentCoroutineContext().ensureActive()
            ScopeLoad.Failed(error.localizedMessage)
        }
    }
}
