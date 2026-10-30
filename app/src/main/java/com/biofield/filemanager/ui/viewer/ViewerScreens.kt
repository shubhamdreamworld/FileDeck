package com.biofield.filemanager.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.biofield.filemanager.R
import com.biofield.filemanager.data.fs.LocalFileSystem
import com.biofield.filemanager.domain.Formatters
import com.biofield.filemanager.ui.common.FileActions
import com.biofield.filemanager.ui.components.BackIconButton
import com.biofield.filemanager.ui.components.EmptyState
import com.biofield.filemanager.ui.util.IntentHelpers
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@HiltViewModel
class ViewerViewModel @Inject constructor(private val fs: LocalFileSystem) : ViewModel() {
    /** Text plus the file size in bytes (read off the main thread, for the header line). */
    suspend fun readText(path: String): Result<Pair<String, Long>> = runCatching {
        withContext(Dispatchers.IO) { fs.readText(path, FileActions.TEXT_PREVIEW_LIMIT) to File(path).length() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageViewerScreen(navController: NavController, path: String) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var failed by remember { mutableStateOf(false) }
    val transformState = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 8f)
        offset = if (scale > 1f) offset + pan else Offset.Zero
    }
    val name = path.substringAfterLast('/')
    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White) },
                navigationIcon = { BackIconButton { navController.popBackStack() } },
                actions = {
                    IconButton(onClick = { IntentHelpers.share(context, listOf(path))?.let { scope.launch { snackbar.showSnackbar(resources.getString(it)) } } }) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.action_share), tint = Color.White)
                    }
                    IconButton(onClick = { IntentHelpers.openWith(context, path, true)?.let { scope.launch { snackbar.showSnackbar(resources.getString(it)) } } }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = stringResource(R.string.viewer_open_external), tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = 0.6f), navigationIconContentColor = Color.White),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (failed) {
            EmptyState(stringResource(R.string.viewer_load_failed), name, modifier = Modifier.padding(padding))
        } else {
            Box(
                Modifier.fillMaxSize().background(Color.Black).padding(padding)
                    .transformable(transformState)
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = {
                            if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                        })
                    },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(File(path)).size(2048).build(),
                    contentDescription = stringResource(R.string.cd_image),
                    contentScale = ContentScale.Fit,
                    onError = { failed = true },
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextViewerScreen(navController: NavController, path: String, vm: ViewerViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val result by produceState<Result<Pair<String, Long>>?>(initialValue = null, path) { value = vm.readText(path) }
    val name = path.substringAfterLast('/')
    LaunchedEffect(result) {
        val failure = result?.exceptionOrNull() ?: return@LaunchedEffect
        // Hand off right away (a snackbar here would block for its whole duration before opening);
        // a Toast survives the pop. Only the size limit gets the "larger than 2 MB" wording.
        val msg = if (failure is LocalFileSystem.FsException) R.string.err_file_too_large_text else R.string.viewer_load_failed
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
        IntentHelpers.openWith(context, path)
        navController.popBackStack()
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackIconButton { navController.popBackStack() } },
                actions = {
                    IconButton(onClick = { IntentHelpers.share(context, listOf(path))?.let { scope.launch { snackbar.showSnackbar(resources.getString(it)) } } }) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.action_share))
                    }
                    IconButton(onClick = { IntentHelpers.openWith(context, path, true) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = stringResource(R.string.viewer_open_external))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val loaded = result?.getOrNull()
        val text = loaded?.first
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (text != null) {
                Text(
                    stringResource(R.string.viewer_lines, text.count { it == '\n' } + 1, Formatters.size(loaded.second)),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                SelectionContainer {
                    Text(
                        text,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(16.dp),
                    )
                }
            }
        }
    }
}
