package com.adabala.naada.ui

import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.DisposableEffect
import android.graphics.Color as AndroidColor
import com.adabala.naada.ui.theme.LocalNaadaStyle
import com.adabala.naada.ui.theme.ThemeChoice
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import androidx.navigation.NavGraph.Companion.findStartDestination
import com.adabala.naada.AppGraph
import com.adabala.naada.NaadaApp
import com.adabala.naada.ui.components.rememberArtColors
import com.adabala.naada.ui.theme.NaadaTheme

val LocalGraph = staticCompositionLocalOf<AppGraph> { error("AppGraph not provided") }
val LocalNav = staticCompositionLocalOf<Nav> { error("Nav not provided") }

fun toast(context: Context, msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

/** Every place the app can go. Ids are URL-encoded so Saavn's odd characters survive. */
class Nav(private val nc: NavHostController) {
    private fun go(route: String) = nc.navigate(route) { launchSingleTop = true }
    fun album(id: String) = go("album/${Uri.encode(id)}")
    fun artist(id: String) = go("artist/${Uri.encode(id)}")
    fun playlist(id: String) = go("playlist/${Uri.encode(id)}")
    fun userPlaylist(id: String) = go("userpl/${Uri.encode(id)}")
    fun charts(lang: String) = go("charts/$lang")
    fun mood(prompt: String) = go("mood/${Uri.encode(prompt)}")
    fun liked() = go("liked")
    fun history() = go("history")
    fun downloads() = go("downloads")
    fun settings() = go("settings")
    fun trivia() = go("trivia")
    fun family() = go("family")
    fun identify() = go("identify")
    fun car() { com.adabala.naada.ui.screens.CarMode.on.value = true }
    fun newReleases(lang: String) = go("newreleases/$lang")
    fun featured(lang: String) = go("featured/$lang")
    fun shared(id: String) = go("shared/${Uri.encode(id)}")
    fun profiles() = go("profiles")
    fun podShow(key: String) = go("podshow/${Uri.encode(key)}")
    fun briefing() = go("briefing")
    fun folder(id: String) = go("folder/${Uri.encode(id)}")
    fun addProfile() = go("addprofile")
    fun admin() = go("admin")
    fun routine() = go("routine")
    fun hits(lang: String) = go("hits/${Uri.encode(lang)}")
    fun fresh(lang: String) = go("fresh/${Uri.encode(lang)}")
    fun listen(code: String = "") = go(if (code.isBlank()) "listen" else "listen?code=${Uri.encode(code)}")
    fun mix(key: String) = go("mix/${Uri.encode(key)}")
    fun wrapped() = go("wrapped")
    fun search(voice: Boolean = false) = go(if (voice) "search?voice=true" else "search")
    fun podcasts() = go("podcasts")
    fun focus() = go("focus")
    fun ringtone(song: com.adabala.naada.data.Song) { com.adabala.naada.playback.RingtoneTarget.song = song; go("ringtone") }

    /** Switch to a main section, keeping each section's own history. */
    fun tab(route: String) {
        nc.navigate(route) {
            popUpTo(nc.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    fun home() { nc.navigate("home") { popUpTo("home") { inclusive = false }; launchSingleTop = true } }
    fun back() { nc.popBackStack() }
}

class MainActivity : ComponentActivity() {

    private val openPlayer = mutableStateOf(false)
    private val sharedId = mutableStateOf<String?>(null)

    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** Once a day per profile: ask the server to refresh blank/dead covers, then sync. */
    private fun repairCoversDaily() {
        val g = (application as NaadaApp).graph
        g.scope.launch {
            kotlinx.coroutines.delay(4000)
            val key = "art_" + (g.profiles.state.value.active ?: "owner")
            val sp = getSharedPreferences("maintenance", MODE_PRIVATE)
            if (System.currentTimeMillis() - sp.getLong(key, 0) < 24 * 3_600_000L) return@launch
            runCatching { g.api.repairArt() }.onSuccess { r ->
                sp.edit().putLong(key, System.currentTimeMillis()).apply()
                if (r.fixed > 0) g.library.scheduleSync()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = (application as NaadaApp).graph
        graph.player.connect()
        graph.updater.checkInBackground()
        repairCoversDaily()
        graph.player.alarmAudio.value = false   // normal listening uses the media volume
        graph.scope.launch { kotlinx.coroutines.delay(15_000); graph.smart.run() }
        handleIntent(intent)

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            CompositionLocalProvider(LocalGraph provides graph) {
                ThemedRoot(graph)
                CrashReportDialog()
            }
        }
    }

    @Composable
    private fun ThemedRoot(graph: AppGraph) {
        val ui by graph.player.ui.collectAsState()
        val settings by graph.settings.state.collectAsState()
        val art = rememberArtColors(if (settings.followArt) ui.song?.image else null)
        val choice = ThemeChoice.of(settings.theme)
        NaadaTheme(
            choice = choice, accent = if (settings.followArt) art?.vibrant else null,
            reduceMotion = settings.reduceMotion, textScale = settings.textScale, largeButtons = settings.largeButtons,
        ) {
            val dark = LocalNaadaStyle.current.dark
            // Fully transparent system bars, with icon colours that match the
            // chosen theme (not the phone's light/dark setting). Without this,
            // 3-button navigation gets a white scrim that ignores the theme.
            DisposableEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                this@MainActivity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                if (Build.VERSION.SDK_INT >= 29) {
                    window.isNavigationBarContrastEnforced = false
                    window.isStatusBarContrastEnforced = false
                }
                onDispose { }
            }
            NaadaRoot(
                openPlayer = openPlayer.value, onPlayerOpened = { openPlayer.value = false },
                sharedId = sharedId.value, onSharedOpened = { sharedId.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true) openPlayer.value = true
        // Shared playlist links: naada://share/<id> or https://<server>/share/<id>
        val data = intent?.data ?: return
        val segs = data.pathSegments
        val id = when {
            data.scheme == "naada" && data.host == "share" -> segs.firstOrNull()
            data.scheme == "naada" && data.host == "listen" -> segs.firstOrNull()?.let { "listen:$it" }
            data.scheme == "naada" && data.host == "do" -> segs.firstOrNull()?.let { "do:$it" }
            segs.size >= 2 && segs[0] == "share" -> segs[1]
            segs.size >= 2 && segs[0] == "listen" -> "listen:${segs[1]}"
            else -> null
        }
        if (!id.isNullOrBlank()) sharedId.value = id
    }

    companion object {
        const val EXTRA_OPEN_PLAYER = "naada.open_player"
    }
}


/** If Naada crashed since it was last opened, show what happened, with a Copy button. */
@androidx.compose.runtime.Composable
private fun CrashReportDialog() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var crash by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(com.adabala.naada.CrashLog.read(context)) }
    val c = crash ?: return
    val text = c.second.lines().take(40).joinToString("\n")
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { com.adabala.naada.CrashLog.clear(context); crash = null },
        title = { androidx.compose.material3.Text("Naada closed unexpectedly") },
        text = {
            androidx.compose.foundation.layout.Column(
                androidx.compose.ui.Modifier.heightIn(max = 380.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())
            ) {
                androidx.compose.material3.Text(
                    java.text.DateFormat.getDateTimeInstance().format(java.util.Date(c.first)) + "\nPlease tap Copy and paste this to Claude.\n\n" + text,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                context.getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("Naada crash", text))
                toast(context, "Copied")
            }) { androidx.compose.material3.Text("Copy") }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = { com.adabala.naada.CrashLog.clear(context); crash = null }) {
                androidx.compose.material3.Text("Close")
            }
        },
    )
}
