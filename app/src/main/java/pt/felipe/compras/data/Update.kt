package pt.felipe.compras.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** A newer build on GitHub: its version code, its name and where its APK is. */
data class Release(val code: Long, val name: String, val apk: String = "")

/**
 * App updates from the repository's GitHub releases: the newest release holds Compras.apk. "Atualizar" downloads it
 * into the app's own folder and hands it to Android's installer, which only accepts it over the installed app if it
 * is signed with the same key. Nothing needs signing in, and it works the same on every Firebase project.
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/felipefc10/compras/releases/latest"
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    /** Reads GitHub's "latest release" answer. Tags are v2.0.<version code>; null when there is no Compras.apk. */
    fun parse(body: String): Release? {
        val o = Json.parseToJsonElement(body) as? JsonObject ?: return null
        val tag = o["tag_name"]?.jsonPrimitive?.content ?: return null
        val code = tag.substringAfterLast('.').toLongOrNull() ?: return null
        val apk = (o["assets"] as? JsonArray)?.map { it.jsonObject }
            ?.firstOrNull { it["name"]?.jsonPrimitive?.content == "Compras.apk" }
            ?.get("browser_download_url")?.jsonPrimitive?.content ?: return null
        return Release(code, tag.removePrefix("v"), apk)
    }

    /** The newest build if it is newer than [installed]. */
    suspend fun check(installed: Long): Release? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json").build()
        http.newCall(req).execute().use { r ->
            if (r.code == 404) return@withContext null // no release yet
            check(r.isSuccessful) { "GitHub respondeu ${r.code}" }
            parse(r.body!!.string())?.takeIf { it.code > installed }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _installing = MutableStateFlow<Int?>(null)
    /** While an update downloads: the percentage done (0 until the size is known); null otherwise. */
    val installing: StateFlow<Int?> = _installing

    /**
     * Downloads [r] and opens Android's installer with it. Runs for the whole app, not one screen, with
     * [UpdateService] keeping the app awake: leaving Compras doesn't restart it. A second tap while it runs does
     * nothing. [onError] gets why it failed.
     */
    fun start(ctx: Context, r: Release, onError: (String) -> Unit) {
        if (_installing.value != null) return
        val app = ctx.applicationContext
        _installing.value = 0
        runCatching { UpdateService.start(app) }
        scope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) { download(app, r.apk) }
                install(app, file)
            }.onFailure { e -> onError("Não foi possível atualizar (${e.message ?: e.javaClass.simpleName}). Tenta outra vez.") }
            _installing.value = null
            runCatching { UpdateService.stop(app) }
        }
    }

    private fun download(ctx: Context, url: String): File {
        val dir = File(ctx.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val part = File(dir, "Compras.apk.part")
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            check(r.isSuccessful) { "download ${r.code}" }
            val body = r.body!!
            val total = body.contentLength()
            var done = 0L
            var shown = -1
            body.byteStream().use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        _installing.value = pct
                        if (pct >= shown + 5) { shown = pct; UpdateService.progress(ctx, pct) }
                    }
                }
            }
            check(total <= 0 || done == total) { "download incompleto" }
        }
        return File(dir, "Compras.apk").also { part.renameTo(it) }
    }

    private fun install(ctx: Context, apk: File) {
        // Android asks once to allow installs from Compras; until then, open that setting instead.
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            error("permite instalar apps da Compras e toca outra vez em Atualizar")
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
