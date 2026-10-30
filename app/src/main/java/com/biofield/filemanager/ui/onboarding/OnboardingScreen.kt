package com.biofield.filemanager.ui.onboarding

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import com.biofield.filemanager.R
import com.biofield.filemanager.data.prefs.UserPrefsRepository
import com.biofield.filemanager.data.repo.PermissionRepository
import com.biofield.filemanager.data.repo.StorageAccess
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val prefs: UserPrefsRepository,
    val permissions: PermissionRepository,
) : ViewModel() {
    fun finish(onDone: () -> Unit) {
        viewModelScope.launch {
            prefs.setOnboardingDone(true)
            onDone()
        }
    }
}

@Composable
fun OnboardingScreen(onDone: () -> Unit, vm: OnboardingViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val pager = rememberPagerState { 3 }
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.permissions.refresh()
    }
    LifecycleResumeEffect(Unit) {
        // Returning from the system "All files access" page: proceed automatically when granted.
        if (vm.permissions.refresh() == StorageAccess.FULL && pager.currentPage == 2) vm.finish(onDone)
        onPauseOrDispose { }
    }
    Scaffold { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { page ->
                val (icon, title, body) = when (page) {
                    0 -> Triple(Icons.Outlined.FolderOpen, R.string.onb_title_1, R.string.onb_body_1)
                    1 -> Triple(Icons.Outlined.Security, R.string.onb_title_2, R.string.onb_body_2)
                    else -> Triple(Icons.Outlined.Lock, R.string.onb_title_3, R.string.onb_body_3)
                }
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        Modifier.size(120.dp).clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(64.dp))
                    }
                    Spacer(Modifier.height(32.dp))
                    Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(body), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val pageIndicator = stringResource(R.string.onb_page_indicator, pager.currentPage + 1, 3)
            Row(
                Modifier.fillMaxWidth().padding(16.dp).semantics { contentDescription = pageIndicator },
                horizontalArrangement = Arrangement.Center,
            ) {
                repeat(3) { i ->
                    Box(
                        Modifier.padding(4.dp).size(if (i == pager.currentPage) 10.dp else 8.dp).clip(MaterialTheme.shapes.extraLarge)
                            .background(if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                    )
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pager.currentPage < 2) {
                    Button(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.onb_next))
                    }
                } else {
                    val allFiles = vm.permissions.allFilesAccessIntent()
                    val runtime = vm.permissions.runtimePermissionsToRequest()
                    if (allFiles != null) {
                        Button(onClick = { vm.permissions.launchAccessSettings(context) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.onb_grant_all_files))
                        }
                    }
                    if (runtime.isNotEmpty()) {
                        val label = if (allFiles == null) R.string.onb_grant_storage else R.string.onb_grant_media
                        androidx.compose.material3.OutlinedButton(onClick = { launcher.launch(runtime) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(label))
                        }
                    }
                    TextButton(onClick = { vm.finish(onDone) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(if (vm.permissions.hasFullAccess()) R.string.onb_done else R.string.onb_skip))
                    }
                }
                Text(
                    stringResource(R.string.onb_privacy), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
        }
    }
}
