package com.adabala.naada.data

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import androidx.core.content.ContextCompat
import com.adabala.naada.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * In-app updates for a sideloaded app: asks your server for the newest
 * GitHub release, downloads the APK with Android's download manager, then
 * hands it to the system installer. Android always asks the user to confirm
 * the install (and the first time, to allow installs from Naada).
 */
class Updater(private val context: Context, private val api: NaadaApi, private val scope: CoroutineScope) {
    sealed interface State {
        data object Idle : State
        data class Available(val release: AppRelease) : State
        data class Downloading(val release: AppRelease) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private var dismissedCode = 0
    private var lastCheck = 0L

    val currentCode get() = BuildConfig.VERSION_CODE

    /** Quiet check (on launch). Throttled to once every 6 hours. */
    fun checkInBackground() {
        if (System.currentTimeMillis() - lastCheck < 6 * 3600_000L) return
        scope.launch { check() }
    }

    /** Returns the newer release, or null if you're up to date. */
    suspend fun check(): AppRelease? {
        lastCheck = System.currentTimeMillis()
        val r = runCatching { api.appLatest() }.getOrNull() ?: return null
        return if (r.versionCode > currentCode && r.apkUrl.isNotBlank()) {
            if (r.versionCode != dismissedCode) _state.value = State.Available(r)
            r
        } else {
            if (_state.value is State.Available) _state.value = State.Idle
            null
        }
    }

    /** Check right away (e.g. after a failure). */
    fun checkNow() { _state.value = State.Idle; scope.launch { check() } }

    fun dismiss() {
        (state.value as? State.Available)?.let { dismissedCode = it.release.versionCode }
        _state.value = State.Idle
    }

    fun download(release: AppRelease) {
        val dm = context.getSystemService(DownloadManager::class.java)
        val name = "Naada-${release.versionName}.apk"
        val req = DownloadManager.Request(Uri.parse(release.apkUrl))
            .setTitle("Naada ${release.versionName}")
            .setDescription("Downloading update")
            .setMimeType(APK_MIME)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, name)
        val id = runCatching { dm.enqueue(req) }.getOrElse {
            _state.value = State.Failed("Couldn't start the download"); return
        }
        _state.value = State.Downloading(release)

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return
                runCatching { context.unregisterReceiver(this) }
                val uri = dm.getUriForDownloadedFile(id)
                if (uri == null) {
                    _state.value = State.Failed("Download failed — try again")
                    return
                }
                _state.value = State.Idle
                val install = Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_MIME)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(install) }
                    .onFailure { _state.value = State.Failed("Open the downloaded file from your notifications to install") }
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED
        )
    }

    companion object { const val APK_MIME = "application/vnd.android.package-archive" }
}
