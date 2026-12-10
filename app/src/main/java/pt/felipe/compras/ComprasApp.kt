package pt.felipe.compras

import android.app.Application
import java.io.File

/**
 * Keeps the error when the app crashes, so it can be shared the next time it opens (there is no crash
 * reporting service: nothing leaves the phone unless you share it).
 */
class ComprasApp : Application() {
    override fun onCreate() {
        super.onCreate()
        pt.felipe.compras.data.FirebaseSetup.start(this)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val info = packageManager.getPackageInfo(packageName, 0)
                crashFile(this).writeText(
                    "Compras ${info.versionName} (${info.longVersionCode}) · Android ${android.os.Build.VERSION.RELEASE} · " +
                        "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\n" +
                        "${java.util.Date()}\n\n${e.stackTraceToString()}",
                )
            }
            previous?.uncaughtException(thread, e)
        }
    }

    companion object {
        fun crashFile(ctx: android.content.Context) = File(ctx.filesDir, "last-crash.txt")
    }
}
