package pt.felipe.compras.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** A newer build published on GitHub. */
data class Release(val code: Int, val name: String, val apkUrl: String, val notes: String)

/**
 * Checks the public releases repo (the code repo is private, so CI mirrors each APK there) and installs updates.
 * The APK is downloaded inside the app and handed to Android's installer, which asks before installing.
 */
object Updater {
    const val REPO = "felipefc10/compras-releases"
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    /** "v2.0.17" -> 17 (the build number is the version code). */
    fun codeOf(tag: String): Int? = Regex("""(\d+)$""").find(tag.trim())?.value?.toIntOrNull()

    /** The latest release if it is newer than [current], from the GitHub API JSON. */
    fun parseLatest(json: String, current: Int): Release? {
        val o = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
        val tag = o["tag_name"]?.jsonPrimitive?.content ?: return null
        val code = codeOf(tag) ?: return null
        if (code <= current) return null
        val apk = o["assets"]?.jsonArray?.firstNotNullOfOrNull { a ->
            a.jsonObject["browser_download_url"]?.jsonPrimitive?.content?.takeIf { it.endsWith(".apk") }
        } ?: return null
        return Release(code, o["name"]?.jsonPrimitive?.content ?: tag, apk, o["body"]?.jsonPrimitive?.content ?: "")
    }

    suspend fun check(current: Int): Release? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("https://api.github.com/repos/$REPO/releases/latest")
                .header("Accept", "application/vnd.github+json").header("User-Agent", "Compras-Android").build()
            http.newCall(req).execute().use { r -> if (r.isSuccessful) parseLatest(r.body!!.string(), current) else null }
        }.getOrNull()
    }

    /** Downloads the APK, reporting progress 0..1. */
    suspend fun download(ctx: Context, rel: Release, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "Compras-${rel.code}.apk")
        http.newCall(Request.Builder().url(rel.apkUrl).header("User-Agent", "Compras-Android").build()).execute().use { r ->
            check(r.isSuccessful) { "HTTP ${r.code}" }
            val body = r.body!!
            val total = body.contentLength().takeIf { it > 0 } ?: -1L
            body.byteStream().use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) progress(done / total.toFloat())
                    }
                }
            }
        }
        out
    }

    /** True when Android lets this app hand an APK to the installer; otherwise opens the setting to allow it. */
    fun canInstall(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()) return true
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return false
    }

    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
