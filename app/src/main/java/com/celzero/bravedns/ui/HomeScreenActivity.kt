// Changed for Lanefork in 2026, see NOTICE.
/*
 * Copyright 2020 RethinkDNS and its authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.ui

import com.celzero.bravedns.ui.compose.chrome.rootNavigationItems
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Configuration.UI_MODE_NIGHT_YES
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.preference.PreferenceManager
import androidx.work.BackoffPolicy
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkRequest
import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.R
import com.celzero.bravedns.backup.BackupHelper
import com.celzero.bravedns.backup.BackupHelper.Companion.BACKUP_FILE_EXTN
import com.celzero.bravedns.backup.BackupHelper.Companion.BACKUP_FILE_EXTN_ALPHA
import com.celzero.bravedns.backup.BackupHelper.Companion.INTENT_SCHEME
import com.celzero.bravedns.backup.RestoreAgent
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.database.RefreshDatabase
import com.celzero.bravedns.database.SmartDnsEndpoint
import com.celzero.bravedns.database.SmartDnsEndpointRepository
import com.celzero.bravedns.service.BraveVPNService
import com.celzero.bravedns.service.FirewallManager
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.service.WireguardManager
import com.celzero.bravedns.ui.activity.PauseActivity
import com.celzero.bravedns.ui.activity.WelcomeActivity
import com.celzero.bravedns.ui.activity.WgMainActivity
import com.celzero.bravedns.util.AndroidUidConfig
import com.celzero.bravedns.util.Constants
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.Logger.LOG_TAG_BACKUP_RESTORE
import com.celzero.bravedns.util.Logger.LOG_TAG_UI
import com.celzero.bravedns.util.NewSettingsManager
import com.celzero.bravedns.util.Themes
import com.celzero.bravedns.util.Themes.Companion.getCurrentTheme
import com.celzero.bravedns.util.Utilities
import com.celzero.bravedns.util.Utilities.isAtleastO_MR1
import com.celzero.bravedns.util.Utilities.isAtleastQ
import com.celzero.bravedns.util.Utilities.showToastUiCentered
import com.celzero.bravedns.util.handleFrostEffectIfNeeded
import com.celzero.bravedns.ui.compose.RethinkTheme
import com.celzero.bravedns.ui.compose.chrome.HomeChromeLayout
import com.celzero.bravedns.ui.compose.simple.isSimpleView
import com.celzero.bravedns.ui.compose.chrome.HomeChromeDialog
import com.celzero.bravedns.ui.compose.chrome.HomeChromeDialogContent
import com.celzero.bravedns.ui.compose.home.HomeTourAnchors
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import com.celzero.bravedns.ui.compose.ActivityFragmentContainer
import androidx.compose.ui.platform.ViewCompositionStrategy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.Manifest
import android.annotation.SuppressLint
import android.net.VpnService
import com.celzero.bravedns.util.Utilities.isAtleast37
import com.celzero.bravedns.util.Utilities.isOtherVpnHasAlwaysOn
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject
import java.util.concurrent.TimeUnit

class HomeScreenActivity : BaseActivity() {
    private var selectedNavigationItem by mutableIntStateOf(R.id.homeScreenFragment)
    private var selectNavigationItem: ((Int) -> Boolean)? = null
    private val chromeDialogs = mutableStateListOf<HomeChromeDialog>()
    private var navigationHost: NavHostFragment? = null
    private var navigationSetupRequested = false
    private var navigationListenerInstalled = false

    private fun selectBottomNavigationItem(itemId: Int) {
        // The former reselected listener is a no-op, including programmatic selection.
        if (selectedNavigationItem == itemId) return
        if (selectNavigationItem?.invoke(itemId) == true) selectedNavigationItem = itemId
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("compose_bottom_navigation_selection", selectedNavigationItem)
    }

    private fun installComposeChrome(savedInstanceState: Bundle?) {
        selectedNavigationItem = savedInstanceState?.getInt(
            "compose_bottom_navigation_selection", R.id.homeScreenFragment
        ) ?: R.id.homeScreenFragment
        val anchors = HomeTourAnchors.forActivity(this)
        setContentView(ComposeView(this).apply {
            id = R.id.container
            // Destination ComposeViews still receive and handle their own platform insets.
            consumeWindowInsets = false
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                RethinkTheme(wide = true) {
                    HomeChromeLayout(
                        selectedItem = selectedNavigationItem,
                        anchors = anchors,
                        onSelect = ::selectBottomNavigationItem,
                        bottomInsets = if (isAtleastO_MR1()) {
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                        } else WindowInsets(0, 0, 0, 0),
                    ) {
                        ActivityFragmentContainer(
                            fragmentManager = supportFragmentManager,
                            containerId = R.id.fragment_container,
                            modifier = Modifier.fillMaxSize(),
                            primaryNavigationHost = true,
                            behindClock = true,
                            createFragment = { NavHostFragment.create(R.navigation.app_navigation) },
                            onFragmentReady = { fragment ->
                                navigationHost = fragment as NavHostFragment
                                if (navigationSetupRequested) setupNavigationItemSelectedListener()
                            },
                        )
                    }
                    chromeDialogs.forEach { dialog ->
                        key(dialog) { HomeChromeDialogContent(dialog) { chromeDialogs.remove(dialog) } }
                    }
                }
            }
        })
    }

    private val persistentState by inject<PersistentState>()
    private val rdb by inject<RefreshDatabase>()
    private val appConfig by inject<AppConfig>()
    private val smartDnsEndpointRepository by inject<SmartDnsEndpointRepository>()

    // TODO: see if this can be replaced with a more robust solution
    // keep track of when app went to background
    private var appInBackground = false
    private var restoreRestartScheduled: Boolean = false

    // TODO - #324 - Usage of isDarkTheme() in all activities.
    private fun Context.isDarkThemeOn(): Boolean {
        return resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                UI_MODE_NIGHT_YES
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(getCurrentTheme(isDarkThemeOn(), persistentState.theme), true)
        super.onCreate(savedInstanceState)
        installComposeChrome(savedInstanceState)

        // The pages themselves keep clear of the clock and of the bar that floats over their end.
        // Its Compose fragment host is created during composition, not synchronously here.

        if (isAtleastQ()) {
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.isAppearanceLightNavigationBars = Themes.isActivityLightTheme(isDarkThemeOn(), persistentState.theme)
            window.isNavigationBarContrastEnforced = false
        }

        // do not launch on board activity when app is running on TV
        if (persistentState.firstTimeLaunch && !isAppRunningOnTv()) {
            launchOnboardActivity()
            return
        }

        handleFrostEffectIfNeeded(persistentState.theme)

        val autoStartFromOnboarding =
            intent?.getBooleanExtra(EXTRA_AUTO_START_VPN, false) == true
        intent?.removeExtra(EXTRA_AUTO_START_VPN)

        val freshInstallSetupJob = updateNewVersion()
        get<com.celzero.bravedns.scheduler.WorkScheduler>().updateDataUsageNow()

        setupNavigationItemSelectedListener()

        val isBackupRestore = isBackupOrRestoreIntent()

        // handle intent receiver for backup/restore
        handleIntent()

        if (autoStartFromOnboarding && !isBackupRestore) {
            maybeAutoStartVpnAfterOnboarding(freshInstallSetupJob)
        }

        observeAppState()

        NewSettingsManager.handleNewSettings()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent()
        openWantedPlace()
    }

    /** The bar below the list of VPNs, a screen of its own, leads back to here. */
    private fun openWantedPlace() {
        val place = intent?.getIntExtra(EXTRA_PLACE, 0) ?: return
        // without a listener there is no page yet; the listener asks again once it is there
        if (place == 0 || !navigationListenerInstalled) return
        intent.removeExtra(EXTRA_PLACE)
        if (place != R.id.vpnServers && rootNavigationItems.any { it.id == place }) selectBottomNavigationItem(place)
    }

    override fun onResume() {
        super.onResume()
        // if app is coming from background, don't reset the activity stack
        if (appInBackground) {
            appInBackground = false
            Logger.d(LOG_TAG_UI, "app restored from background, maintaining activity stack")
        }
    }

    override fun onPendingRestoreRestart() {
        triggerRestoreRestart()
    }

    // check if app running on TV
    private fun isAppRunningOnTv(): Boolean {
        return try {
            val uiModeManager: UiModeManager = getSystemService(UI_MODE_SERVICE) as UiModeManager
            uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        } catch (_: Exception) {
            false
        }
    }

    private fun isInForeground(): Boolean {
        return !this.isFinishing && !this.isDestroyed
    }

    // the note that a restore leaves behind; what the intent says does not count, as any app can send one
    private fun isPostRestorePending(): Boolean {
        return PreferenceManager.getDefaultSharedPreferences(this)
            .getBoolean(BackupHelper.PREF_PENDING_POST_RESTORE, false)
    }

    private fun isBackupFileUri(uri: Uri?): Boolean {
        if (uri == null) return false
        val name = BackupHelper.getBackupFileNameFromUri(this, uri)
        if (name.endsWith(BACKUP_FILE_EXTN, ignoreCase = true) ||
            name.endsWith(BACKUP_FILE_EXTN_ALPHA, ignoreCase = true)
        ) {
            return true
        }
        val path = uri.path.orEmpty()
        return path.endsWith(BACKUP_FILE_EXTN, ignoreCase = true) ||
            path.endsWith(BACKUP_FILE_EXTN_ALPHA, ignoreCase = true)
    }

    private fun handleIntent() {
        val currentIntent = this.intent ?: return
        val scheme = currentIntent.scheme
        val isSupportedFileScheme =
            scheme.equals(INTENT_SCHEME, ignoreCase = true) ||
                scheme.equals("file", ignoreCase = true)

        if (isSupportedFileScheme && currentIntent.data != null) {
            val uri = currentIntent.data
            currentIntent.data = null
            if (isBackupFileUri(uri)) {
                Logger.i(LOG_TAG_UI, "handleIntent: backup intent")
                handleRestoreProcess(uri)
            } else {
                Logger.i(LOG_TAG_UI, "handleIntent: non-backup uri intent ($uri)")
                val expectedExtension =
                    if (Utilities.isAlphaBuild()) BACKUP_FILE_EXTN_ALPHA else BACKUP_FILE_EXTN
                showToastUiCentered(
                    this,
                    getString(R.string.brbs_restore_invalid_file, expectedExtension),
                    Toast.LENGTH_LONG
                )
            }
        } else if (isSupportedFileScheme) {
            Logger.i(LOG_TAG_UI, "handleIntent: restore intent with null data")
            showToastUiCentered(
                this,
                getString(R.string.brbs_restore_no_uri_toast),
                Toast.LENGTH_SHORT
            )
        }

        if (isPostRestorePending()) {
            Logger.i(LOG_TAG_UI, "Restart from restore, so refreshing app database...")
            com.celzero.bravedns.service.Blocklists.afterRestore()
            io {
                com.celzero.bravedns.service.TimedRules.afterRestore()
                // post-restore DB work must run here (fresh Room connections, post
                // process restart): the restore worker's close()/reopen() cycle
                // permanently poisons the previous process' RoomDatabase instances
                rdb.refresh(RefreshDatabase.ACTION_REFRESH_RESTORE) {
                    PreferenceManager.getDefaultSharedPreferences(applicationContext)
                        .edit(commit = true) {
                            putBoolean(BackupHelper.PREF_PENDING_POST_RESTORE, false)
                        }
                    com.celzero.bravedns.service.EarlierDays.startAgain(applicationContext)
                }
            }
        } else {
            io { com.celzero.bravedns.service.EarlierDays.startAgain(applicationContext) }
        }
    }

    private fun handleRestoreProcess(uri: Uri?) {
        if (uri == null) {
            showToastUiCentered(
                this,
                getString(R.string.brbs_restore_no_uri_toast),
                Toast.LENGTH_SHORT
            )
            return
        }

        // alpha builds accept only .rbka backups, other builds only .rbk
        val expectedExtension =
            if (Utilities.isAlphaBuild()) BACKUP_FILE_EXTN_ALPHA else BACKUP_FILE_EXTN
        val fileName =
            BackupHelper.getBackupFileNameFromUri(this, uri).ifBlank {
                uri.path?.substringAfterLast('/').orEmpty()
            }
        if (fileName.isNotBlank() && !fileName.endsWith(expectedExtension, ignoreCase = true)) {
            Logger.w(
                LOG_TAG_UI,
                "invalid backup file selected: $fileName, expected extension: $expectedExtension"
            )
            showToastUiCentered(
                this,
                getString(R.string.brbs_restore_invalid_file, expectedExtension),
                Toast.LENGTH_LONG
            )
            return
        }

        showRestoreDialog(uri)
    }

    private fun showRestoreDialog(uri: Uri) {
        if (!isInForeground()) return

        chromeDialogs += HomeChromeDialog(
            title = getString(R.string.brbs_restore_dialog_title),
            message = getString(R.string.brbs_restore_dialog_message),
            positiveLabel = getString(R.string.brbs_restore_dialog_positive),
            negativeLabel = getString(R.string.lbl_cancel),
            onPositive = {
                startAndObserveRestore(uri)
            },
        )
    }

    private fun startAndObserveRestore(fileUri: Uri) {
        lifecycleScope.launch {
            val active = withContext(Dispatchers.IO) {
                BackupHelper.isBackupRestoreActive(this@HomeScreenActivity)
            }
            if (active) {
                Logger.w(LOG_TAG_BACKUP_RESTORE, "backup/restore already active, dropping restore")
                showToastUiCentered(
                    this@HomeScreenActivity,
                    getString(R.string.brbs_backup_restore_in_progress),
                    Toast.LENGTH_SHORT
                )
                return@launch
            }
            try {
                contentResolver.takePersistableUriPermission(
                    fileUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Non-persistable URI grants still remain valid for the active process/worker
            }
            if (!BackupPassword.unlock(this@HomeScreenActivity, fileUri, null)) return@launch
            Logger.i(LOG_TAG_BACKUP_RESTORE, "invoke worker to initiate the restore process")
            val data = Data.Builder()
            data.putString(BackupHelper.DATA_BUILDER_RESTORE_URI, fileUri.toString())

            val importWorker =
                OneTimeWorkRequestBuilder<RestoreAgent>()
                    .setInputData(data.build())
                    .setBackoffCriteria(
                        BackoffPolicy.LINEAR,
                        WorkRequest.MIN_BACKOFF_MILLIS,
                        TimeUnit.MILLISECONDS
                    )
                    .addTag(RestoreAgent.TAG)
                    .build()
            // unique work shared with backup: a concurrent backup or restore would
            // close/copy the same database files and corrupt them
            val workManager = WorkManager.getInstance(applicationContext)
            workManager.enqueueUniqueWork(
                BackupHelper.BACKUP_RESTORE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                importWorker
            )
            val accepted = try {
                withContext(Dispatchers.IO) {
                    workManager.getWorkInfosForUniqueWork(BackupHelper.BACKUP_RESTORE_WORK_NAME)
                        .get()
                        .any { it.id == importWorker.id }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                true
            }
            if (!accepted) {
                showToastUiCentered(
                    this@HomeScreenActivity,
                    getString(R.string.brbs_backup_restore_in_progress),
                    Toast.LENGTH_SHORT
                )
                return@launch
            }
            observeRestoreWorker(importWorker.id)
        }
    }

    private fun observeRestoreWorker(workId: java.util.UUID?) {
        if (workId == null) return
        val workManager = WorkManager.getInstance(this.applicationContext)

        // observe by id, not by tag: the tag query also returns terminal WorkInfos of
        // previous restore attempts and emits them immediately upon registration
        // (pruneWork is async). Reacting to a stale FAILED/CANCELLED info here cancelled
        // the just-started, running restore (JobCancellationException inside the worker).
        workManager.getWorkInfoByIdLiveData(workId).observe(this) { workInfo ->
            if (workInfo == null) return@observe
            Logger.i(
                LOG_TAG_BACKUP_RESTORE,
                "WorkManager state: ${workInfo.state} for ${RestoreAgent.TAG}"
            )
            if (WorkInfo.State.SUCCEEDED == workInfo.state) {
                val logsSkipped = workInfo.outputData.getBoolean(BackupHelper.DATA_LOGS_SKIPPED, false)
                triggerRestoreRestart(logsSkipped)
            } else if (
                WorkInfo.State.CANCELLED == workInfo.state ||
                WorkInfo.State.FAILED == workInfo.state
            ) {
                val reason = workInfo.outputData.getString(BackupHelper.DATA_ERROR_REASON)
                val msgRes = BackupHelper.resolveRestoreErrorMessageRes(reason)
                showToastUiCentered(
                    this,
                    getString(msgRes),
                    Toast.LENGTH_LONG
                )
                // no cancelAllWorkByTag here: the observed work is already terminal and
                // a tag-scoped cancel would only kill a different, running restore
                workManager.pruneWork()
                if (
                    BackupHelper.isRestoreRestartPending &&
                    !BackupHelper.isRestoreRestartScheduled &&
                    !restoreRestartScheduled
                ) {
                    restoreRestartScheduled = true
                    BackupHelper.scheduleAppRestart(applicationContext)
                }
            } else { // state == enqueued, running, blocked
                // no-op
            }
        }
    }

    private fun triggerRestoreRestart(logsSkipped: Boolean = false) {
        if (BackupHelper.isRestoreRestartScheduled || restoreRestartScheduled) return
        restoreRestartScheduled = true
        val toastRes =
            if (logsSkipped) R.string.brbs_restore_complete_logs_skipped_toast
            else R.string.brbs_restore_complete_toast
        showToastUiCentered(
            this,
            getString(toastRes),
            Toast.LENGTH_LONG
        )
        WorkManager.getInstance(applicationContext).pruneWork()
        // restart the app so that Room gets fresh SQLite connections
        BackupHelper.scheduleAppRestart(applicationContext)
    }

    private fun observeAppState() {
        VpnController.connectionStatus.observe(this) {
            if (it == BraveVPNService.State.PAUSED) {
                startActivity(Intent().setClass(this, PauseActivity::class.java))
                finish()
            }
        }
    }

    private fun removeThisMethod() {
        persistentState.goMaxMemory = -1L

        // change the persistent state for defaultDnsUrl, if its google.com (only for v055d)
        // TODO: remove this post v054.
        // this is to fix the default dns url, as the default dns url is changed from
        // dns.google.com to dns.google. In servers.xml default ips available for dns.google
        // so changing the default dns url to dns.google
        if (persistentState.defaultDnsUrl.contains("dns.google.com")) {
            persistentState.defaultDnsUrl = Constants.DEFAULT_DNS_LIST[2].url
        }
        try {
            io {
                rdb.addNewApp(AndroidUidConfig.ANDROID.uid)
                rdb.addNewApp(AndroidUidConfig.SYSTEM.uid)
                rdb.addNewApp(AndroidUidConfig.RADIO.uid)
                rdb.addNewApp(AndroidUidConfig.MEDIA.uid)
                rdb.addNewApp(AndroidUidConfig.MDNSR.uid)
                rdb.addNewApp(AndroidUidConfig.GPS.uid)
                rdb.addNewApp(AndroidUidConfig.DNS.uid)
            }
        } catch (e: Exception) {
            Logger.w(LOG_TAG_UI, "err adding new app: ${e.message}", e)
        }

        // migrate smart dns users to the "No Filter" option, remove this post v057.
        io { migrateSmartDnsSelectionIfNeeded() }

        // delete residue wgs from database, remove this post v055o
        io { WireguardManager.deleteResidueWgs() }
    }

    // v057: previously smart dns was a single selection stored only in persistent state
    // with no per-option record. now the options live in the SmartDnsEndpoint table
    private suspend fun migrateSmartDnsSelectionIfNeeded() {
        try {
            // user did not use smart dns previously, nothing to migrate
            if (!appConfig.isSmartDnsEnabled()) return

            val endpoints = smartDnsEndpointRepository.getSmartDnsEndpoints()

            val target = endpoints.firstOrNull { SmartDnsEndpoint.isPrivacyMode(it.dnsMode) } ?: return

            val selected = appConfig.getSelectedSmartDnsEndpoint()
            if (selected != null) return

            Logger.i(LOG_TAG_UI, "migrating smart dns selection (id: ${target.id})")
            appConfig.enableSmartDns(target.id)
        } catch (e: Exception) {
            Logger.w(LOG_TAG_UI, "err migrating smart dns selection: ${e.message}", e)
        }
    }

    private fun launchOnboardActivity() {
        val onboardIntent = Intent(this, WelcomeActivity::class.java)
        intent?.data?.let { uri ->
            onboardIntent.setDataAndType(uri, intent?.type)
            onboardIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        intent?.extras?.let { onboardIntent.putExtras(it) }
        startActivity(onboardIntent)
        finish()
    }

    private fun isBackupOrRestoreIntent(): Boolean {
        val currentIntent = this.intent ?: return false
        return currentIntent.scheme?.equals(INTENT_SCHEME, ignoreCase = true) == true ||
            currentIntent.scheme?.equals("file", ignoreCase = true) == true ||
            isPostRestorePending()
    }

    @SuppressLint("InlinedApi")
    private fun maybeAutoStartVpnAfterOnboarding(setupJob: Job?) {
        lifecycleScope.launch(Dispatchers.IO) {
            setupJob?.join()
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                if (VpnController.state().activationRequested) return@withContext
                if (isOtherVpnHasAlwaysOn(this@HomeScreenActivity)) return@withContext
                if (
                    isAtleast37() &&
                    ContextCompat.checkSelfPermission(
                        this@HomeScreenActivity,
                        Manifest.permission.ACCESS_LOCAL_NETWORK
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    return@withContext
                }
                val canStart = try {
                    VpnService.prepare(this@HomeScreenActivity) == null
                } catch (_: Exception) {
                    false
                }
                if (canStart) {
                    Logger.i(LOG_TAG_UI, "Auto-starting VPN after onboarding completion")
                    VpnController.start(this@HomeScreenActivity)
                }
            }
        }
    }

    private fun updateNewVersion(): Job? {
        if (!isNewVersion()) return null

        val prevVersion = persistentState.appVersion
        // no need to show new settings on first time launch
        if (persistentState.appVersion != 0) {
            // if app version is not 0, then it means the app is updated
            NewSettingsManager.initializeNewSettings()
            Logger.i(LOG_TAG_UI, "app version already set, so its update, showing new settings")
        }
        val version = getLatestVersion()
        Logger.i(LOG_TAG_UI, "new version detected, updating the app version, version: $version")
        persistentState.appVersion = version
        persistentState.showWhatsNewChip = true
        persistentState.appUpdateTimeTs = System.currentTimeMillis()

        val setupJob = if (prevVersion <= 53) {
            val rethinkUid = android.os.Process.myUid()
            lifecycleScope.launch(Dispatchers.IO) {
                // 53-v055u, exempt rethink as the firewall rules is now stricter compared to prev versions.
                // remove this if we have a proper ui to communicate those to users.
                FirewallManager.exemptRethinkApp(rethinkUid)
            }
        } else {
            null
        }

        // FIXME: remove this post v054
        removeThisMethod()
        return setupJob
    }

    private fun isNewVersion(): Boolean {
        val versionStored = persistentState.appVersion
        val version = getLatestVersion()
        return (version != 0 && version != versionStored)
    }

    private fun getLatestVersion(): Int {
        Logger.i(LOG_TAG_UI, "base version code: ${BuildConfig.BASE_VERSION_CODE}")
        return BuildConfig.BASE_VERSION_CODE
    }

    override fun onStop() {
        super.onStop()
        // mark that app is going to background
        appInBackground = true
        Logger.v(LOG_TAG_UI, "home screen activity is stopped, app going to background")
    }

    /**
     * The Back handler that was added last comes first. This one is added after those of the
     * navigation library, which know neither the bar nor that About belongs to the settings. It
     * lives as long as the host of the pages, so that a page with a step of its own to go back
     * still comes before it, also when the app returns from the background.
     */
    private fun handleOnBackPressed(pages: LifecycleOwner) {
        onBackPressedDispatcher.addCallback(
            pages,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val currentId =
                        (supportFragmentManager.findFragmentById(R.id.fragment_container) as? NavHostFragment)
                            ?.navController?.currentDestination?.id
                    val homeId = R.id.homeScreenFragment

                    when {
                        currentId == homeId -> {
                            finish()
                        }
                        currentId == R.id.aboutFragment -> selectBottomNavigationItem(R.id.configureFragment)
                        else -> {
                            // Navigate home via the item-selected listener; an
                            // extra navigate here would replace the fragment twice.
                            selectBottomNavigationItem(homeId)
                        }
                    }
                }
            }
        )
    }


    private fun bottomNavNavOptions(popUpTo: Int, inclusive: Boolean): NavOptions =
        NavOptions.Builder()
            .setPopUpTo(popUpTo, inclusive)
            .build()

    private fun setupNavigationItemSelectedListener() {
        navigationSetupRequested = true
        // Composition can attach after onCreate. Install exactly once when the stable NavHost
        // is available, without changing the startup/controller call order below onCreate.
        if (navigationListenerInstalled) return
        val navController = navigationHost?.navController ?: return
        val btmNavView = findViewById<View>(R.id.container)
        navigationListenerInstalled = true
        // The bar names the page that is open, however one came to it.
        navController.addOnDestinationChangedListener { _, page, _ -> selectedNavigationItem = page.id }
        navigationHost?.let(::handleOnBackPressed)

        val homeId = R.id.homeScreenFragment

        selectNavigationItem = selection@ { itemId ->
            if (itemId == R.id.vpnServers) {
                // the VPN list is a screen of its own, so the highlight stays where it was
                startActivity(Intent(this, WgMainActivity::class.java).putExtra(WgMainActivity.EXTRA_AS_PLACE, true).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
                return@selection false
            }
            // Prevent re-navigating if we are already on this destination.
            if (navController.currentDestination?.id == itemId) return@selection false

            // Defer so the selector animation renders before fragment inflation.
            btmNavView.post {
                when (itemId) {
                    homeId -> {
                        navController.navigate(
                            homeId,
                            null,
                            bottomNavNavOptions(homeId, true)
                        )
                    }

                    else -> {
                        navController.navigate(
                            itemId,
                            null,
                            bottomNavNavOptions(homeId, false)
                        )
                    }
                }
            }
            true
        }
        openWantedPlace()
    }

    /** About is a page of the settings, so the bar does not name it. */
    internal fun openAbout() = selectBottomNavigationItem(R.id.aboutFragment)

    private fun io(f: suspend () -> Unit) {
        lifecycleScope.launch(Dispatchers.IO) { f() }
    }

    companion object {
        const val EXTRA_AUTO_START_VPN = "extra_auto_start_vpn"
        private const val EXTRA_PLACE = "place"

        /** Leads to one of [rootNavigationItems], in the home screen that is already open. */
        internal fun place(context: Context, id: Int): Intent =
            Intent(context, HomeScreenActivity::class.java).putExtra(EXTRA_PLACE, id).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
