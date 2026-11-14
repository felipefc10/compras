package pt.felipe.compras.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.firebase.appdistribution.FirebaseAppDistribution
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** A newer build waiting in Firebase App Distribution. */
data class Release(val code: Long, val name: String)

/**
 * App updates through Firebase App Distribution: only the Google accounts invited as testers can see or
 * download a build. Compras only asks "is there a newer build?"; the install happens in Google's App Tester
 * app, so Compras needs no permission to install apps.
 */
object Updater {
    private const val TESTER_APP = "dev.firebase.appdistribution"
    private const val TESTER_WEB = "https://appdistribution.firebase.google.com/testerapps"
    private val dist get() = FirebaseAppDistribution.getInstance()

    /** True once this phone has signed in with an invited Google account (asked once, in the browser). */
    val signedIn: Boolean get() = dist.isTesterSignedIn

    suspend fun signIn() { dist.signInTester().await() }

    /** The newest build if it is newer than the one installed. */
    suspend fun check(): Release? = dist.checkForNewRelease().await()?.let { Release(it.versionCode, it.displayVersion) }

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    private val _installing = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
    /** While an update downloads: the percentage done (0 until the size is known); null otherwise. */
    val installing: kotlinx.coroutines.flow.StateFlow<Int?> = _installing

    /**
     * Downloads the newest build and opens Android's installer with it, no browser involved. Runs for the whole
     * app, not one screen, with [UpdateService] keeping the app awake: leaving Compras doesn't restart it.
     * A second tap while it runs does nothing. [onError] gets why it failed (not called when you cancel the install).
     */
    fun start(ctx: Context, onError: (String) -> Unit) {
        if (_installing.value != null) return
        val app = ctx.applicationContext
        _installing.value = 0
        runCatching { UpdateService.start(app) }
        scope.launch {
            runCatching {
                if (!signedIn) signIn()
                var shown = -1
                dist.updateApp().addOnProgressListener { p ->
                    val total = p.apkFileTotalBytes
                    val pct = if (total > 0) (p.apkBytesDownloaded * 100 / total).toInt() else 0
                    _installing.value = pct
                    if (pct >= shown + 5) { shown = pct; UpdateService.progress(app, pct) }
                }.await()
            }.onFailure { e ->
                val code = (e as? com.google.firebase.appdistribution.FirebaseAppDistributionException)?.errorCode
                if (code != com.google.firebase.appdistribution.FirebaseAppDistributionException.Status.INSTALLATION_CANCELED)
                    onError("Não foi possível atualizar (${code?.name ?: e.javaClass.simpleName}). Tenta outra vez.")
            }
            _installing.value = null
            runCatching { UpdateService.stop(app) }
        }
    }

    /** Opens App Tester (or its web page when the app isn't installed), where the new build is one tap away. */
    fun open(ctx: Context) {
        val intent = ctx.packageManager.getLaunchIntentForPackage(TESTER_APP) ?: Intent(Intent.ACTION_VIEW, Uri.parse(TESTER_WEB))
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
