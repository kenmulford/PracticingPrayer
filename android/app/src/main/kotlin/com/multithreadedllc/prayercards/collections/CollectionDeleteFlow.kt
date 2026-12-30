package com.multithreadedllc.prayercards.collections

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.BoundOverlayWindow
import com.multithreadedllc.prayercards.ConfirmDialog
import com.multithreadedllc.prayercards.DialogAction
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.TouchTargetMargin
import com.multithreadedllc.prayercards.accentTextButtonColors
import com.multithreadedllc.prayercards.focusRing
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionDeleteOption
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import kotlinx.coroutines.Dispatchers

/**
 * The one way a screen deletes a collection: the question, the delete and its errors. A null
 * [collectionId] shows nothing, and the caller holds the ID in saveable state. [onDeleted] is called
 * after a delete, and [onDismiss] when the flow ends any other way.
 */
@Composable
fun CollectionDeleteFlow(
    services: AppServices,
    collectionId: Long?,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
) {
    if (collectionId == null) return
    val announce = rememberAnnouncer()
    val model = viewModel {
        CollectionDeleteModel(
            calls = StoreCollectionCalls { checkNotNull(services.database) },
            session = services.confidential,
            ioDispatcher = Dispatchers.IO,
            reconcileReminders = { services.reconcileReminders() },
            announce = announce,
        )
    }
    val state by model.state.collectAsStateWithLifecycle()
    val dismiss by rememberUpdatedState(onDismiss)
    val deleted by rememberUpdatedState(onDeleted)

    LaunchedEffect(model, collectionId) { model.start(collectionId) }
    LaunchedEffect(model, state) {
        val ended = state as? CollectionDeleteState.Ended ?: return@LaunchedEffect
        if (ended.id != collectionId) return@LaunchedEffect
        model.reset()
        if (ended.isDeleted) deleted() else dismiss()
    }

    when (val current = state) {
        is CollectionDeleteState.Asking -> CollectionDeleteQuestion(
            name = current.name,
            onUnassign = { model.delete(CollectionDeleteOption.UnassignCards) },
            onDeleteAll = { model.delete(CollectionDeleteOption.DeleteAll) },
            onCancel = model::end,
        )

        is CollectionDeleteState.Failed -> CollectionErrorDialog(
            title = stringResource(R.string.couldnt_delete),
            message = current.message,
            onDismiss = model::end,
        )

        else -> Unit
    }
}

/** Posts a result to the shared snackbar. A model keeps it past the screen, so it holds no activity. */
@Composable
internal fun rememberAnnouncer(): (Int) -> Unit {
    val context = LocalContext.current.applicationContext
    val snackbar = LocalAppSnackbar.current
    return remember(context, snackbar) { { message -> snackbar.show(context.getString(message)) } }
}

@Composable
internal fun CollectionDeleteQuestion(
    name: String,
    onUnassign: () -> Unit,
    onDeleteAll: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ConfirmDialog(
        title = stringResource(R.string.delete_named, name),
        confirm = DialogAction(stringResource(R.string.delete_all_cards_and_prayers), onDeleteAll, destructive = true),
        onDismiss = onCancel,
        modifier = modifier,
        secondAction = DialogAction(stringResource(R.string.unassign_cards), onUnassign),
    )
}

/** An error of the editor or the delete flow, with [message] scrolling when it is too tall. */
@Composable
internal fun CollectionErrorDialog(
    title: String,
    message: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            BoundOverlayWindow()
            TextButton(onClick = onDismiss, colors = accentTextButtonColors(), modifier = Modifier.focusRing(CircleShape, 0.dp, TouchTargetMargin)) {
                Text(stringResource(R.string.ok))
            }
        },
        modifier = modifier,
        title = { Text(title) },
        text = message?.let {
            { Text(it, Modifier.verticalScroll(rememberScrollState())) }
        },
    )
}

/** The page is drawn too, because a preview of a dialog alone has no size to render. */
@FormFactorPreviews
@Composable
private fun CollectionDeleteQuestionPreview() {
    PracticingPrayerTheme {
        Surface(Modifier.fillMaxSize()) {
            CollectionDeleteQuestion(name = "Church", onUnassign = {}, onDeleteAll = {}, onCancel = {})
        }
    }
}
