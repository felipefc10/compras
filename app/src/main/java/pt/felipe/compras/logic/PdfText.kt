package pt.felipe.compras.logic

import java.util.zip.Inflater

/**
 * Reads the printed rows of a text PDF (like Continente's "talão digital") without a PDF library:
 * inflates the page content streams, collects the text drawn with Tj/TJ at each Td/Tm position,
 * and joins pieces on the same line left to right. Images and fonts are skipped.
 */
object PdfText {
    private data class Piece(val x: Double, val y: Double, val text: String)

    fun rows(pdf: ByteArray): List<String> {
        val s = String(pdf, Charsets.ISO_8859_1)
        val pieces = mutableListOf<Piece>()
        var i = 0
        while (true) {
            val k = s.indexOf("stream", i)
            if (k < 0) break
            if (k >= 3 && s.startsWith("end", k - 3)) { i = k + 6; continue }
            val dict = s.substring(s.lastIndexOf("<<", k).coerceAtLeast(0), k)
            var start = k + 6
            if (start < s.length && s[start] == '\r') start++
            if (start < s.length && s[start] == '\n') start++
            val end = s.indexOf("endstream", start)
            if (end < 0) break
            val isContent = "/Image" !in dict && "/Length1" !in dict && "/Subtype" !in dict
            if (isContent) {
                val raw = pdf.copyOfRange(start, end)
                val data = if ("FlateDecode" in dict) inflate(raw) else raw
                if (data != null) pieces += textPieces(String(data, Charsets.ISO_8859_1))
            }
            i = end + 9
        }
        return toRows(pieces)
    }

    /** Text rows straight from a page's content operators (also used by tests). */
    fun rowsFromContent(content: String): List<String> = toRows(textPieces(content))

    private fun inflate(b: ByteArray): ByteArray? = runCatching {
        val inf = Inflater()
        inf.setInput(b)
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0) { if (inf.needsInput() || inf.needsDictionary()) break }
            out.write(buf, 0, n)
        }
        inf.end()
        out.toByteArray()
    }.getOrNull()

    private val BLOCK = Regex("""\bBT\b([\s\S]*?)\bET\b""")
    private val TD = Regex("""(-?[\d.]+)\s+(-?[\d.]+)\s+T[dD]""")
    private val TM = Regex("""-?[\d.]+\s+-?[\d.]+\s+-?[\d.]+\s+-?[\d.]+\s+(-?[\d.]+)\s+(-?[\d.]+)\s+Tm""")
    private val TJ = Regex("""\(((?:\\.|[^\\)])*)\)\s*Tj|\[((?:\\.|[^\]])*)\]\s*TJ""")
    private val STR = Regex("""\(((?:\\.|[^\\)])*)\)""")

    private fun textPieces(content: String): List<Piece> = BLOCK.findAll(content).mapNotNull { m ->
        val b = m.groupValues[1]
        val pos = TD.find(b)?.groupValues ?: TM.find(b)?.groupValues
        val text = TJ.findAll(b).joinToString("") { t ->
            if (t.groupValues[1].isNotEmpty() || t.value.endsWith("Tj")) unescape(t.groupValues[1])
            else STR.findAll(t.groupValues[2]).joinToString("") { unescape(it.groupValues[1]) }
        }
        if (text.isBlank()) null else Piece(pos?.get(1)?.toDoubleOrNull() ?: 0.0, pos?.get(2)?.toDoubleOrNull() ?: 0.0, text)
    }.toList()

    /** PDF string escapes: \ddd octal, \n \r \t \( \) \\. Byte 0x80 is the euro sign in these receipts. */
    fun unescape(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '\\' || i == s.length - 1) { sb.append(c); i++; continue }
            val n = s[i + 1]
            when {
                n in '0'..'7' -> {
                    var j = i + 1
                    var v = 0
                    while (j < s.length && j < i + 4 && s[j] in '0'..'7') { v = v * 8 + (s[j] - '0'); j++ }
                    sb.append(if (v == 0x80) '€' else v.toChar())
                    i = j
                }
                n == 'n' -> { sb.append('\n'); i += 2 }
                n == 'r' -> { sb.append('\r'); i += 2 }
                n == 't' -> { sb.append('\t'); i += 2 }
                else -> { sb.append(n); i += 2 }
            }
        }
        return sb.toString()
    }

    /** Pieces within ~2 points of height are one printed row; rows top to bottom, pieces left to right. */
    private fun toRows(pieces: List<Piece>): List<String> {
        val rows = mutableListOf<MutableList<Piece>>()
        for (p in pieces.sortedByDescending { it.y }) {
            val r = rows.lastOrNull()
            if (r != null && kotlin.math.abs(r.first().y - p.y) < 2.0) r += p else rows += mutableListOf(p)
        }
        return rows.map { r -> r.sortedBy { it.x }.joinToString("  ") { it.text.trim() }.trim() }.filter { it.isNotEmpty() }
    }
}
