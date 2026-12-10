package pt.felipe.compras.data

import android.content.Context
import android.content.Intent
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Base64

/** The Firebase project a phone keeps its lists in. Not secret: Firebase's security rules protect the data. */
@Serializable
data class FirebaseConfig(
    val projectId: String,
    val appId: String,
    val apiKey: String,
    /** The project's "Web client" OAuth id; needed only for "Entrar com Google". */
    val webClientId: String? = null,
)

/** What a phone needs to join: the project, and optionally a list in it. Shared as text or as a QR code. */
@Serializable
data class Invite(val firebase: FirebaseConfig, val list: String? = null) {
    /** "COMPRAS:" and the invite as base64url JSON: survives chat apps, e-mail and QR codes unchanged. */
    fun encode(): String = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(json.encodeToString(this).toByteArray())

    companion object {
        const val PREFIX = "COMPRAS:"
        private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
        private val token = Regex("""COMPRAS:([A-Za-z0-9_-]+={0,2})""", RegexOption.IGNORE_CASE)

        /** Finds an invite anywhere in [text] (a whole pasted message is fine). Null if there is none or it is damaged. */
        fun find(text: String): Invite? = token.find(text.replace(Regex("\\s"), ""))?.groupValues?.get(1)?.let { b ->
            runCatching {
                val i = json.decodeFromString<Invite>(String(Base64.getUrlDecoder().decode(b.trimEnd('='))))
                i.takeIf { it.firebase.projectId.isNotBlank() && it.firebase.appId.startsWith("1:") && it.firebase.apiKey.isNotBlank() }
            }.getOrNull()
        }
    }
}

/**
 * Starts Firebase on this phone. Compras has no Firebase project of its own: each person brings theirs (see
 * SETUP-FIREBASE.md) and the phone keeps its settings. A build made with a google-services.json starts from that
 * instead, and the phone keeps a copy, so leaving the file out of a later build changes nothing on that phone.
 */
object FirebaseSetup {
    private const val KEY = "firebase"
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    /** True once Firebase is running; until then the app shows only the setup screen. */
    var ready: Boolean = false
        private set

    var config: FirebaseConfig? = null
        private set

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("compras", Context.MODE_PRIVATE)

    /** Called once as the app starts, before anything uses Firebase. */
    fun start(ctx: Context) {
        val saved = prefs(ctx).getString(KEY, null)?.let { runCatching { json.decodeFromString<FirebaseConfig>(it) }.getOrNull() }
        val built = FirebaseApp.getApps(ctx).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
        if (built != null) {
            // Settings written into the build: keep them on the phone for the builds that come without them.
            val o = built.options
            val c = FirebaseConfig(o.projectId ?: "", o.applicationId, o.apiKey, builtClientId(ctx))
            if (saved != c) prefs(ctx).edit().putString(KEY, json.encodeToString(c)).apply()
            config = c; ready = true
        } else if (saved != null) {
            runCatching { FirebaseApp.initializeApp(ctx, saved.options()) }.onSuccess { config = saved; ready = true }
        }
    }

    /** First start: uses [c] from now on. */
    fun use(ctx: Context, c: FirebaseConfig) {
        check(!ready) { "Firebase já está ligado" }
        FirebaseApp.initializeApp(ctx, c.options())
        prefs(ctx).edit().putString(KEY, json.encodeToString(c)).apply()
        config = c; ready = true
    }

    /**
     * Moves this phone to another project (or, with null, back to the setup screen): Firebase can't change
     * project while running, so the app restarts. [list] is the list to open after the restart.
     */
    fun switchTo(ctx: Context, c: FirebaseConfig?, list: String?) {
        prefs(ctx).edit().apply {
            if (c == null) remove(KEY) else putString(KEY, json.encodeToString(c))
            if (list == null) remove("listId") else putString("listId", list)
        }.commit()
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(launch)
        Runtime.getRuntime().exit(0)
    }

    private fun FirebaseConfig.options() =
        FirebaseOptions.Builder().setProjectId(projectId).setApplicationId(appId).setApiKey(apiKey).build()

    /** The Google sign-in id a google-services.json writes into the build, if the project had Google sign-in on. */
    private fun builtClientId(ctx: Context): String? =
        ctx.resources.getIdentifier("default_web_client_id", "string", ctx.packageName).takeIf { it != 0 }?.let(ctx::getString)
}
