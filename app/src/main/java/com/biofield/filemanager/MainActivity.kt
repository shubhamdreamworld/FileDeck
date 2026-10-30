package com.biofield.filemanager

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.compose.rememberNavController
import com.biofield.filemanager.data.db.ConflictPolicy
import com.biofield.filemanager.data.db.OperationDao
import com.biofield.filemanager.data.prefs.UserPrefs
import com.biofield.filemanager.data.prefs.UserPrefsRepository
import com.biofield.filemanager.data.repo.PermissionRepository
import com.biofield.filemanager.ops.OperationRepository
import com.biofield.filemanager.ops.OperationRunner
import com.biofield.filemanager.ui.nav.AppNavHost
import com.biofield.filemanager.ui.nav.BrowseRoute
import com.biofield.filemanager.ui.nav.OperationsRoute
import com.biofield.filemanager.ui.theme.AppTheme
import com.biofield.filemanager.ui.util.IntentHelpers
import com.biofield.filemanager.work.WorkScheduler
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val prefsRepo: UserPrefsRepository,
    private val ops: OperationRepository,
    private val runner: OperationRunner,
    private val dao: OperationDao,
    private val work: WorkScheduler,
    private val permissions: PermissionRepository,
) : ViewModel() {
    val prefs: StateFlow<UserPrefs?> = prefsRepo.prefs.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val conflict = runner.conflict

    /** Pending deep-link folder from an ACTION_VIEW intent. */
    val pendingFolder = MutableStateFlow<String?>(null)
    val pendingShowOperations = MutableStateFlow(false)

    init {
        viewModelScope.launch {
            work.schedulePeriodic()
            // Journal recovery: anything left PENDING/RUNNING from a killed process resumes now, as do
            // operations paused by the Android 15 time limit ("open the app to continue").
            val resumed = dao.resumeTimedOut()
            if (resumed > 0 || dao.pendingOrRunning().isNotEmpty()) ops.startService()
        }
    }

    /** The POST_NOTIFICATIONS prompt is shown once; afterwards the user manages it in system settings. */
    fun markNotificationAsked() {
        viewModelScope.launch { prefsRepo.setNotificationAsked(true) }
    }

    fun resolveConflict(policy: ConflictPolicy, applyToAll: Boolean) {
        val c = conflict.value ?: return
        viewModelScope.launch {
            if (applyToAll) {
                runner.clearConflict()
                ops.resolveConflict(c.opId, policy)
            } else {
                runner.answerConflictOnce(c.opId, policy)
                ops.resume(c.opId)
            }
        }
    }

    /** First launch with full access: build the filename index once in the background. */
    fun buildIndexIfNeeded() {
        val p = prefs.value ?: return
        if (p.indexBuiltAt == 0L && permissions.refresh() == com.biofield.filemanager.data.repo.StorageAccess.FULL) work.indexNow()
    }

    fun onIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == MainActivity.ACTION_SHOW_OPERATIONS) {
            pendingShowOperations.value = true
            return
        }
        IntentHelpers.directoryFromIntent(intent)?.let { pendingFolder.value = it }
    }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var permissions: PermissionRepository
    private val vm: MainViewModel by viewModels()

    private val notificationLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        splash.setKeepOnScreenCondition { vm.prefs.value == null }
        if (savedInstanceState == null) vm.onIntent(intent)
        setContent {
            val prefs by vm.prefs.collectAsStateWithLifecycle()
            val p = prefs ?: return@setContent
            AppTheme(themeMode = p.themeMode, dynamicColor = p.dynamicColor) {
                val navController = rememberNavController()
                val startAtOnboarding = remember { !p.onboardingDone }
                AppNavHost(
                    navController = navController,
                    startAtOnboarding = startAtOnboarding,
                    onRequestAccess = { permissions.launchAccessSettings(this) },
                )
                val folder by vm.pendingFolder.collectAsStateWithLifecycle()
                LaunchedEffect(folder, p.onboardingDone) {
                    if (folder != null && p.onboardingDone) {
                        navController.navigate(BrowseRoute(folder))
                        vm.pendingFolder.value = null
                    }
                }
                val showOps by vm.pendingShowOperations.collectAsStateWithLifecycle()
                LaunchedEffect(showOps) {
                    if (showOps) {
                        navController.navigate(OperationsRoute)
                        vm.pendingShowOperations.value = false
                    }
                }
                ConflictDialogHost(vm)
                LaunchedEffect(p.onboardingDone) {
                    if (p.onboardingDone) {
                        if (!p.notificationAsked) {
                            requestNotificationsIfNeeded()
                            vm.markNotificationAsked()
                        }
                        vm.buildIndexIfNeeded()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        vm.onIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        permissions.refresh()
    }

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    companion object {
        const val ACTION_SHOW_OPERATIONS = "com.biofield.filemanager.action.SHOW_OPERATIONS"
    }
}

/** Global conflict dialog: shown whenever the runner pauses an ASK-policy operation. */
@Composable
private fun ConflictDialogHost(vm: MainViewModel) {
    val conflict by vm.conflict.collectAsStateWithLifecycle()
    val c = conflict ?: return
    var applyAll by remember(c) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { },
        title = { Text(stringResource(R.string.dialog_conflict_title, c.name)) },
        text = {
            Column {
                Text(stringResource(R.string.dialog_conflict_body))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = applyAll, onCheckedChange = { applyAll = it })
                    Text(stringResource(R.string.conflict_apply_all))
                }
            }
        },
        confirmButton = {
            // FlowRow so the three actions wrap onto a second line at large font scales (review item 7)
            // instead of being clipped off the dialog's right edge.
            FlowRow(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { vm.resolveConflict(ConflictPolicy.SKIP, applyAll) }) { Text(stringResource(R.string.conflict_skip)) }
                TextButton(onClick = { vm.resolveConflict(ConflictPolicy.KEEP_BOTH, applyAll) }) { Text(stringResource(R.string.conflict_keep_both)) }
                TextButton(onClick = { vm.resolveConflict(ConflictPolicy.REPLACE, applyAll) }) { Text(stringResource(R.string.conflict_replace)) }
            }
        },
    )
}
