package pt.felipe.compras.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.firebase.appdistribution.FirebaseAppDistribution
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

    /** Opens App Tester (or its web page when the app isn't installed), where the new build is one tap away. */
    fun open(ctx: Context) {
        val intent = ctx.packageManager.getLaunchIntentForPackage(TESTER_APP) ?: Intent(Intent.ACTION_VIEW, Uri.parse(TESTER_WEB))
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
