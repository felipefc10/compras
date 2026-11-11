package pt.felipe.compras.stores

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import pt.felipe.compras.data.Product
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** What the app needs from the stores; an interface so tests can fake it. */
interface StoreApi {
    suspend fun search(store: String, query: String): List<Product>
    suspend fun price(url: String): PriceResult
    /** Product for a scanned barcode: the store's own listing (with price) when it supports barcode search, else Open Food Facts (name only). */
    suspend fun byBarcode(store: String?, ean: String): Product? = null
}

data class PriceResult(val store: String, val price: Double, val available: Boolean, val ean: String = "")

class StoreException(message: String) : Exception(message)

/**
 * Search + price lookup for Continente, Pingo Doce and Auchan (all Salesforce Commerce Cloud sites).
 * `fetch` downloads a page; the default uses OkHttp.
 */
class Stores(private val fetch: suspend (String) -> String = ::httpGet) : StoreApi {

    companion object {
        val HOSTS = mapOf(
            "continente" to "www.continente.pt",
            "pingodoce" to "www.pingodoce.pt",
            "auchan" to "www.auchan.pt",
        )
        val ONLINE = HOSTS.keys
        /** Stores whose search accepts a barcode. */
        val BARCODE get() = BARCODE_SEARCH

        private const val UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
        private val client by lazy {
            OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
        }

        suspend fun httpGet(url: String): String = withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url)
                .header("User-Agent", if (url.contains("openfoodfacts.org")) "Compras/2.0 (Android shopping list)" else UA).header("Accept-Language", "pt-PT,pt;q=0.9").header("Accept", "text/html")
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) throw StoreException("HTTP ${res.code} from ${URI(url).host}")
                res.body?.string() ?: ""
            }
        }

        fun searchUrl(store: String, q: String): String {
            val e = URLEncoder.encode(q, "UTF-8")
            return when (store) {
                "continente" -> "https://www.continente.pt/pesquisa/?q=$e"
                "pingodoce" -> "https://www.pingodoce.pt/on/demandware.store/Sites-pingo-doce-Site/default/Search-Show?q=$e"
                "auchan" -> "https://www.auchan.pt/pt/pesquisa?q=$e"
                else -> throw StoreException("Unknown store: $store")
            }
        }

        fun parse(store: String, html: String): List<Product> = when (store) {
            "continente" -> parseContinente(html)
            "pingodoce" -> parsePingoDoce(html)
            "auchan" -> parseAuchan(html)
            else -> throw StoreException("Unknown store: $store")
        }
    }

    override suspend fun search(store: String, query: String): List<Product> {
        val html = fetch(searchUrl(store, query))
        // Reading a page is heavy work, kept off the main thread. A store may show one product twice (a sponsored
        // tile and the normal one): once is enough, and lists use the product id as their key.
        return withContext(Dispatchers.Default) {
            parse(store, html).filter { it.id.isNotEmpty() && it.name.isNotEmpty() && it.price != null }.distinctBy { it.id }.take(30)
        }
    }

    override suspend fun price(url: String): PriceResult {
        val host = runCatching { URI(url).host }.getOrNull()
        val store = HOSTS.entries.firstOrNull { it.value == host }?.key ?: throw StoreException("Host not allowed: $host")
        val html = fetch(url)
        return withContext(Dispatchers.Default) { priceFrom(store, html) }
    }

    private fun priceFrom(store: String, html: String): PriceResult {
        var p: Double? = null
        for (m in Regex("<script type=\"application/ld\\+json\">([\\s\\S]*?)</script>").findAll(html)) {
            val data = runCatching { Json.parseToJsonElement(m.groupValues[1].trim()) }.getOrNull() ?: continue
            val list = if (data is JsonArray) data.toList() else listOf(data)
            for (d in list) {
                val o = d as? JsonObject ?: continue
                if (o.str("@type") == "Product") {
                    val offers = o["offers"].let { if (it is JsonArray) it.firstOrNull() else it } as? JsonObject
                    p = num(offers?.str("price") ?: offers?.str("lowPrice"))
                }
            }
            if (p != null) break
        }
        if (p == null) p = num(Regex("class=\"value\" content=\"([0-9.]+)\"").find(html)?.groupValues?.get(1))
        if (p == null) throw StoreException("Price not found on page")
        val unavailable = Regex("Indispon[ií]vel</span>\\s*</div>\\s*</div>\\s*<div class=\"pwc-price-wrap").containsMatchIn(html)
        val ean = Regex("\"gtin(?:13|8|12)?\"\\s*:\\s*\"(\\d{8,14})\"").find(html)?.groupValues?.get(1) ?: ""
        return PriceResult(store, p, !unavailable, ean)
    }

    override suspend fun byBarcode(store: String?, ean: String): Product? {
        val code = ean.filter { it.isDigit() }
        if (code.length < 8) return null
        // Continente and Auchan search by barcode and return exactly that product, with today's price.
        if (store in BARCODE_SEARCH) {
            runCatching { search(store!!, code).firstOrNull() }.getOrNull()?.let { return it.copy(ean = code) }
        }
        return openFoodFacts(code)
    }

    /** Open Food Facts: free public product database (name, brand, size, photo), no prices. */
    suspend fun openFoodFacts(ean: String): Product? = runCatching {
        val body = fetch("https://world.openfoodfacts.org/api/v2/product/$ean.json?fields=product_name,product_name_pt,brands,quantity,image_front_small_url")
        val root = Json.parseToJsonElement(body) as JsonObject
        if (root["status"].prim() != "1") return null
        val p = root["product"] as? JsonObject ?: return null
        val name = (p["product_name_pt"].prim()?.ifBlank { null } ?: p["product_name"].prim()).orEmpty().trim()
        val brand = p["brands"].prim().orEmpty().split(",").first().trim()
        if (name.isEmpty()) return null
        Product(
            id = ean, name = if (brand.isNotEmpty() && !name.contains(brand, true)) "$name $brand" else name, brand = brand,
            size = p["quantity"].prim().orEmpty(), image = p["image_front_small_url"].prim().orEmpty(), ean = ean,
        )
    }.getOrNull()
}

/** Stores whose search box finds a product by its barcode (Pingo Doce's doesn't). */
val BARCODE_SEARCH = setOf("continente", "auchan")

/* ---------------- parsing helpers ---------------- */

private val ENTITIES = mapOf(
    "quot" to "\"", "amp" to "&", "lt" to "<", "gt" to ">", "apos" to "'", "nbsp" to " ", "euro" to "€",
    "ordm" to "º", "ordf" to "ª", "deg" to "°", "aacute" to "á", "agrave" to "à", "acirc" to "â", "atilde" to "ã",
    "auml" to "ä", "ccedil" to "ç", "eacute" to "é", "egrave" to "è", "ecirc" to "ê", "iacute" to "í",
    "oacute" to "ó", "ocirc" to "ô", "otilde" to "õ", "uacute" to "ú", "uuml" to "ü", "ntilde" to "ñ",
    "Aacute" to "Á", "Agrave" to "À", "Acirc" to "Â", "Atilde" to "Ã", "Ccedil" to "Ç", "Eacute" to "É",
    "Ecirc" to "Ê", "Iacute" to "Í", "Oacute" to "Ó", "Ocirc" to "Ô", "Otilde" to "Õ", "Uacute" to "Ú",
    "reg" to "®", "trade" to "™", "copy" to "©",
)

fun decode(s: String): String = Regex("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z]+);").replace(s) { m ->
    val e = m.groupValues[1]
    when {
        e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
        e.startsWith("#") -> e.substring(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
        else -> ENTITIES[e] ?: m.value
    }
}

private fun clean(s: String?): String =
    decode((s ?: "").replace(Regex("<[^>]*>"), " ")).replace(Regex("\\s+"), " ").trim()

private fun attr(html: String, name: String): String {
    val m = Regex("$name=([\"'])([\\s\\S]*?)\\1").find(html) ?: return ""
    return decode(m.groupValues[2])
}

private fun json(s: String): JsonObject? = runCatching { Json.parseToJsonElement(s) as? JsonObject }.getOrNull()

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonElement?.prim(): String? = (this as? JsonPrimitive)?.contentOrNull

fun num(s: String?): Double? {
    if (s == null) return null
    val m = Regex("(\\d+(?:[.,]\\d+)?)").find(s.replace(Regex("\\s"), "")) ?: return null
    return m.groupValues[1].replace(',', '.').toDoubleOrNull()
}

/** "6,33€/kg" | "1.75 €/Kg" | "0.46 Kg | 10,41 €/Kg" -> (6.33, "kg") */
fun parseUnit(text: String?): Pair<Double?, String?> {
    val t = clean(text)
    val m = Regex("(\\d+(?:[.,]\\d+)?)\\s*€\\s*/\\s*([a-zA-Z]+)").find(t) ?: return null to null
    return m.groupValues[1].replace(',', '.').toDouble() to m.groupValues[2].lowercase()
}

private val SMALL = setOf("de", "da", "do", "das", "dos", "e", "com", "sem", "em", "a", "o", "para")

/** Title-case shouty names like "KETCHUP AUCHAN TOP DOWN 560G". */
fun tidyName(s: String): String {
    if (s != s.uppercase()) return s
    return s.lowercase().split(" ").mapIndexed { i, w ->
        when {
            w.any { it.isDigit() } -> w
            i > 0 && w in SMALL -> w
            else -> w.replaceFirstChar { it.uppercase() }
        }
    }.joinToString(" ")
}

private fun sizeFromName(name: String): String =
    Regex("(\\d+(?:[.,]\\d+)?\\s?(?:x\\s?\\d+(?:[.,]\\d+)?\\s?)?(?:kg|g|gr|ml|cl|l|lt|un|unid)\\b)", RegexOption.IGNORE_CASE)
        .find(name)?.groupValues?.get(1) ?: ""

private fun chunks(html: String, marker: String): List<String> = html.split(marker).drop(1)

private fun group(html: String, pattern: String): String? = Regex(pattern).find(html)?.groupValues?.get(1)

private fun withUnit(p: Product, unitText: String?): Product {
    val (u, unit) = parseUnit(unitText)
    return p.copy(unitPrice = u, unit = unit)
}

private fun parseContinente(html: String): List<Product> = chunks(html, "class=\"product-tile col-product-tile").map { t ->
    val info = json(attr(t, "data-product-tile-impression")) ?: JsonObject(emptyMap())
    val href = group(t, "href=\"(https://www\\.continente\\.pt/produto/[^\"]+)\"") ?: ""
    val img = group(t, "class=\"ct-tile-image[^\"]*\"[^>]*data-src=\"([^\"]+)\"") ?: ""
    val size = clean(group(t, "class=\"pwc-tile--quantity[^\"]*\">([\\s\\S]*?)</p>"))
    val unitTxt = group(t, "class=\"pwc-tile--price-secondary[^\"]*\">([\\s\\S]*?)</div>")
    val listTxt = group(t, "class=\"list[^\"]*\">([\\s\\S]*?)</div>")
    val listPrice = listTxt?.let { num(clean(it).replace(Regex("PVPR", RegexOption.IGNORE_CASE), "")) }
    val price = num(info["price"].prim())
    withUnit(
        Product(
            id = info["id"].prim() ?: "", name = clean(info["name"].prim()), brand = clean(info["brand"].prim()),
            size = size, price = price, promo = listPrice != null && price != null && listPrice > price,
            url = href, image = decode(img),
        ),
        unitTxt,
    )
}

private fun parsePingoDoce(html: String): List<Product> = chunks(html, "class=\"product-tile-pd\"").map { t ->
    val items = json(attr(t, "data-gtm-info"))?.get("items") as? JsonArray
    val info = items?.firstOrNull() as? JsonObject ?: JsonObject(emptyMap())
    val href = group(t, "class=\"product-name-link\">\\s*<a href=\"([^\"]+)\"") ?: ""
    val img = group(t, "class=\"product-tile-component-image\"[^>]*src=\"([^\"]+)\"")
        ?: group(t, "<img[^>]*src=\"([^\"]+)\"[^>]*class=\"product-tile-component-image\"") ?: ""
    val unitTxt = clean(group(t, "class=\"product-unit\">([\\s\\S]*?)</div>"))
    val name = clean(info["item_name"].prim())
    val brand = clean(info["item_brand"].prim())
    withUnit(
        Product(
            id = info["item_id"].prim() ?: "",
            name = if (brand.isNotEmpty() && !name.lowercase().contains(brand.lowercase())) "$name $brand" else name,
            brand = brand, size = unitTxt.split("|").first().trim(), price = num(info["price"].prim()),
            promo = (num(info["discount"].prim()) ?: 0.0) > 0,
            url = if (href.isNotEmpty()) URI("https://www.pingodoce.pt").resolve(href.replace(" ", "%20")).toString() else "",
            image = decode(img),
        ),
        unitTxt,
    )
}

private fun parseAuchan(html: String): List<Product> = chunks(html, "class=\"product-tile auc-product-tile").map { t ->
    val info = json(attr(t, "data-gtm")) ?: JsonObject(emptyMap())
    val urls = json(attr(t, "data-urls")) ?: JsonObject(emptyMap())
    val img = if (t.contains(Regex("class=\"tile-image"))) group(t, "<img[^>]*data-src=\"([^\"]+)\"") ?: "" else ""
    val unitTxt = group(t, "class=\"auc-measures--price-per-unit\">([\\s\\S]*?)</span>")
    val name = tidyName(clean(info["name"].prim()))
    withUnit(
        Product(
            id = info["id"].prim() ?: "", name = name, brand = tidyName(clean(info["brand"].prim())),
            size = sizeFromName(name), price = num(info["price"].prim()),
            promo = t.contains("auc-price__promotion__label"),
            url = urls["absoluteProductUrl"].prim() ?: "", image = decode(img),
        ),
        unitTxt,
    )
}
