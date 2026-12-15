package com.chiraglabs.meru.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data class UpdateAvailable(
        val availableVersionCode: Int,
        val isFlexibleAllowed: Boolean,
    ) : UpdateUiState
    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
    ) : UpdateUiState
    data object Downloaded : UpdateUiState
}

class InAppUpdateHelper(private val context: Context) {

    private val appUpdateManager: AppUpdateManager by lazy {
        AppUpdateManagerFactory.create(context)
    }

    private var cachedUpdateInfo: AppUpdateInfo? = null


    private val installListener = InstallStateUpdatedListener { state ->
        when (state.installStatus()) {
            InstallStatus.DOWNLOADING -> {
                _updateState.value = UpdateUiState.Downloading(
                    bytesDownloaded = state.bytesDownloaded(),
                    totalBytes = state.totalBytesToDownload(),
                )
            }
            InstallStatus.DOWNLOADED -> {
                _updateState.value = UpdateUiState.Downloaded
            }
            InstallStatus.FAILED, InstallStatus.CANCELED -> {
                _updateState.value = UpdateUiState.Idle
            }
            else -> Unit
        }
    }

    init {
        // Registered for the process lifetime: this helper is Application-scoped,
        // so unregistering on Activity destroy would permanently kill download
        // progress for the rest of the process (there is no re-register path).
        try {
            appUpdateManager.registerListener(installListener)
        } catch (_: Exception) {}
    }

    private var isSimulatingDebug = false

    fun simulateUpdateAvailableForTesting() {
        isSimulatingDebug = true
        _updateState.value = UpdateUiState.UpdateAvailable(
            availableVersionCode = 5,
            isFlexibleAllowed = true,
        )
    }

    fun checkForUpdate(onResult: ((Boolean) -> Unit)? = null) {
        if (isSimulatingDebug) {
            onResult?.invoke(true)
            return
        }
        try {
            appUpdateManager.appUpdateInfo.addOnSuccessListener { info ->
                if (isSimulatingDebug) return@addOnSuccessListener
                cachedUpdateInfo = info
                when {
                    info.installStatus() == InstallStatus.DOWNLOADED -> {
                        _updateState.value = UpdateUiState.Downloaded
                        onResult?.invoke(true)
                    }
                    info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE -> {
                        val flexible = info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)
                        _updateState.value = UpdateUiState.UpdateAvailable(
                            availableVersionCode = info.availableVersionCode(),
                            isFlexibleAllowed = flexible,
                        )
                        onResult?.invoke(true)
                    }
                    else -> {
                        _updateState.value = UpdateUiState.Idle
                        onResult?.invoke(false)
                    }
                }
            }.addOnFailureListener {
                if (!isSimulatingDebug) {
                    _updateState.value = UpdateUiState.Idle
                    onResult?.invoke(false)
                }
            }
        } catch (_: Exception) {
            if (!isSimulatingDebug) {
                _updateState.value = UpdateUiState.Idle
                onResult?.invoke(false)
            }
        }
    }

    fun startUpdate(activity: Activity) {
        val info = cachedUpdateInfo
        if (info != null && info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) {
            try {
                val options = AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build()
                appUpdateManager.startUpdateFlowForResult(info, activity, options, UPDATE_REQUEST_CODE)
                return
            } catch (_: Exception) {
                // Fall back to Play Store app
            }
        }
        openPlayStore(activity)
    }

    fun completeUpdate() {
        try {
            appUpdateManager.completeUpdate()
        } catch (_: Exception) {}
    }

    companion object {
        const val UPDATE_REQUEST_CODE = 9001

        // Process-wide, so the update banner can read it without building the
        // helper (and Play Core) during the app's first frame.
        private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
        val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

        fun openPlayStore(context: Context) {
            val pkg = context.packageName
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
    }
}
