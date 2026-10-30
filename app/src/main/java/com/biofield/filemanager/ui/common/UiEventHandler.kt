package com.biofield.filemanager.ui.common

import android.content.Context
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import com.biofield.filemanager.R
import com.biofield.filemanager.ui.nav.ArchiveRoute
import com.biofield.filemanager.ui.nav.BrowseRoute
import com.biofield.filemanager.ui.nav.ImageViewerRoute
import com.biofield.filemanager.ui.nav.OperationsRoute
import com.biofield.filemanager.ui.nav.TextViewerRoute
import com.biofield.filemanager.ui.util.IntentHelpers
import kotlinx.coroutines.flow.Flow

/** Routes [UiEvent]s from a view model to navigation, intents and snackbars. */
@Composable
fun HandleUiEvents(
    events: Flow<UiEvent>,
    navController: NavController,
    snackbar: SnackbarHostState,
    onOpenFolder: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    LaunchedEffect(events) {
        events.collect { ev -> handle(ev, context, navController, snackbar, onOpenFolder) }
    }
}

private suspend fun handle(
    ev: UiEvent,
    context: Context,
    nav: NavController,
    snackbar: SnackbarHostState,
    onOpenFolder: ((String) -> Unit)?,
) {
    when (ev) {
        is UiEvent.Message -> {
            val r = snackbar.showSnackbar(ev.text, actionLabel = ev.actionLabel, duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) ev.action?.invoke()
        }
        is UiEvent.OpenImage -> nav.navigate(ImageViewerRoute(ev.path))
        is UiEvent.OpenText -> nav.navigate(TextViewerRoute(ev.path))
        is UiEvent.OpenArchive -> nav.navigate(ArchiveRoute(ev.path))
        is UiEvent.OpenFolder -> if (onOpenFolder != null) onOpenFolder(ev.path) else nav.navigate(BrowseRoute(ev.path))
        is UiEvent.OpenExternal -> IntentHelpers.openWith(context, ev.path, ev.chooser)?.let { snackbar.showSnackbar(context.getString(it)) }
        is UiEvent.Share -> IntentHelpers.share(context, ev.paths)?.let { snackbar.showSnackbar(context.getString(it)) }
        is UiEvent.OperationStarted -> {
            val r = snackbar.showSnackbar(context.getString(R.string.op_started), actionLabel = context.getString(R.string.op_view), duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) nav.navigate(OperationsRoute)
        }
        is UiEvent.CopyPath -> {
            IntentHelpers.copyToClipboard(context, "path", ev.path)
            snackbar.showSnackbar(context.getString(R.string.path_copied))
        }
    }
}
