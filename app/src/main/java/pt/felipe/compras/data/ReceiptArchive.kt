package pt.felipe.compras.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Keeps every receipt that was read: the photo (downscaled), the text recognition rows, what the parser made of
 * them and what you confirmed. Kept only on this phone (nothing goes to the database); "Exportar talões" in
 * Definições shares them as one ZIP, so the reading can be checked and improved from real examples.
 */
object ReceiptArchive {
    private fun dir(ctx: Context) = File(ctx.filesDir, "receipts").apply { mkdirs() }

    /** A JPEG of at most ~600 KB: sharp enough to re-read later, small enough to keep many on the phone. */
    fun compress(ctx: Context, uri: Uri): ByteArray? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > 2400) sample *= 2
        val bmp = ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }!!
        var w = bmp.width.coerceAtMost(1600)
        var quality = 82
        while (true) {
            val scaled = if (w < bmp.width) Bitmap.createScaledBitmap(bmp, w, bmp.height * w / bmp.width, true) else bmp
            val out = ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
            if (out.size < 600_000 || w < 500) return@runCatching out
            if (quality > 62) quality -= 10 else w = w * 3 / 4
        }
        @Suppress("UNREACHABLE_CODE")
        null as ByteArray?
    }.getOrNull()

    /** Saves one receipt on the phone. Returns its id. */
    suspend fun save(ctx: Context, image: Uri?, source: String, rows: List<String>, store: String?, parsed: List<Map<String, Any?>>, applied: List<Map<String, Any?>>, pdf: ByteArray? = null): String =
        withContext(Dispatchers.IO) {
            val id = "r-" + System.currentTimeMillis().toString(36)
            image?.let { compress(ctx, it) }?.let { File(dir(ctx), "$id.jpg").writeBytes(it) }
            pdf?.let { File(dir(ctx), "$id.pdf").writeBytes(it) }
            val json = JSONObject()
                .put("at", System.currentTimeMillis()).put("source", source).put("store", store ?: JSONObject.NULL)
                .put("rows", JSONArray(rows)).put("parsed", JSONArray(parsed.map(::JSONObject))).put("applied", JSONArray(applied.map(::JSONObject)))
            File(dir(ctx), "$id.json").writeText(json.toString())
            id
        }

    private fun ids(ctx: Context): Set<String> =
        dir(ctx).listFiles { x -> x.name.endsWith(".json") }.orEmpty().map { it.nameWithoutExtension }.toSet()

    fun count(ctx: Context): Int = ids(ctx).size

    /** The receipts already put in an export ZIP (kept outside the receipts folder so it never ends up in one). */
    private fun exportedFile(ctx: Context) = File(ctx.filesDir, "receipts-exported.txt")
    private fun exported(ctx: Context): Set<String> =
        exportedFile(ctx).takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }?.toSet().orEmpty()

    /** How many saved receipts have been exported at least once. */
    fun exportedCount(ctx: Context): Int = (ids(ctx) intersect exported(ctx)).size

    /**
     * Deletes the receipts that were exported: their photo or PDF and what was read. Prices and purchases already
     * applied to the list stay. Returns how many were deleted.
     */
    suspend fun deleteExported(ctx: Context): Int = withContext(Dispatchers.IO) {
        val gone = ids(ctx) intersect exported(ctx)
        for (f in dir(ctx).listFiles().orEmpty()) if (f.nameWithoutExtension in gone) f.delete()
        File(File(ctx.cacheDir, "receipts"), "talaos-compras.zip").delete()
        exportedFile(ctx).writeText((exported(ctx) - gone).joinToString("\n"))
        gone.size
    }

    /** All saved receipts in one ZIP (photos + JSON + a short README), ready to share. */
    suspend fun exportZip(ctx: Context): File = withContext(Dispatchers.IO) {
        val out = File(File(ctx.cacheDir, "receipts").apply { mkdirs() }, "talaos-compras.zip")
        val files = dir(ctx).listFiles().orEmpty().sortedBy { it.name }
        java.util.zip.ZipOutputStream(out.outputStream()).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("LEIA-ME.txt"))
            z.write(README.toByteArray()); z.closeEntry()
            for (f in files) {
                z.putNextEntry(java.util.zip.ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
        }
        exportedFile(ctx).writeText((exported(ctx) + files.filter { it.name.endsWith(".json") }.map { it.nameWithoutExtension }).joinToString("\n"))
        out
    }

    private const val README = """Talões lidos pela app Compras.
Cada talão tem <id>.jpg (a foto) ou <id>.pdf (talão digital) e <id>.json com:
  rows    - o texto que o telemóvel leu, linha a linha
  parsed  - o que a app percebeu (produto, quantidade, preço)
  applied - o que confirmaste (item, quantidade, preço por embalagem)
Diferenças entre parsed e applied mostram onde a leitura deve melhorar.
"""

    private fun JSONObject.toMap(): Map<String, Any?> = keys().asSequence().associateWith { k -> opt(k).takeIf { it != JSONObject.NULL } }
}
