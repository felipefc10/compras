package pt.felipe.compras.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri

/** Receipt photos, prepared for reading and for keeping. */
object Photos {
    /**
     * The photo the right way up (phones store it sideways and note the turn in the file), at most [maxSide] pixels
     * on its long side. Null when it can't be decoded.
     */
    fun upright(ctx: Context, uri: Uri, maxSide: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
        val raw = ctx.contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }!!
        val turn = runCatching {
            ctx.contentResolver.openInputStream(uri)!!.use { ExifInterface(it) }
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val m = Matrix()
        when (turn) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
        }
        val long = maxOf(raw.width, raw.height)
        if (long > maxSide) m.postScale(maxSide.toFloat() / long, maxSide.toFloat() / long)
        if (m.isIdentity) raw
        else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { if (it !== raw) raw.recycle() }
    }.getOrNull()

    /**
     * Black print on white paper: grey, with everything as light as the paper (faded logos and watermarks printed
     * behind the text) pushed to white and the faint print darkened. Thermal receipts fade; this brings them back.
     * [text] = corners (x, y four times) of the text already found: ink and paper are measured there, because the
     * table or cloth around the receipt can be most of the photo.
     */
    fun contrast(src: Bitmap, text: List<List<Double>> = emptyList()): Bitmap {
        val w = src.width
        val h = src.height
        // Luminance spread from a sample of the pixels: the darkest 1 % is ink, the paper starts around 40 %.
        val hist = IntArray(256)
        val row = IntArray(w)
        fun measure(x0: Int, y0: Int, x1: Int, y1: Int, step: Int) {
            if (x1 <= x0) return
            for (y in y0 until y1 step step) {
                src.getPixels(row, 0, w, x0, y, x1 - x0, 1)
                for (x in 0 until x1 - x0 step step) hist[lum(row[x])]++
            }
        }
        for (c in text) {
            val xs = c.filterIndexed { i, _ -> i % 2 == 0 }
            val ys = c.filterIndexed { i, _ -> i % 2 == 1 }
            measure(xs.min().toInt().coerceIn(0, w), ys.min().toInt().coerceIn(0, h), xs.max().toInt().coerceIn(0, w), ys.max().toInt().coerceIn(0, h), 2)
        }
        if (hist.sum() < 1000) measure(0, 0, w, h, 4)
        val n = hist.sum()
        fun pct(p: Double): Int { var acc = 0; for (i in 0..255) { acc += hist[i]; if (acc >= n * p) return i }; return 255 }
        val black = pct(0.01)
        val white = maxOf(pct(0.40), black + 16)
        val lut = IntArray(256) { v ->
            val t = ((v - black).toDouble() / (white - black)).coerceIn(0.0, 1.0)
            (Math.pow(t, 1.5) * 255).toInt()
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) {
            src.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) { val g = lut[lum(row[x])]; row[x] = (0xFF shl 24) or (g shl 16) or (g shl 8) or g }
            out.setPixels(row, 0, w, 0, y, w, 1)
        }
        return out
    }

    private fun lum(c: Int) = ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
}
