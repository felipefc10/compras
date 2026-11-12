package pt.felipe.compras.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Market
import pt.felipe.compras.logic.eur
import pt.felipe.compras.logic.suggestStock
import pt.felipe.compras.logic.usePerWeek
import java.text.SimpleDateFormat
import java.util.Locale

private val PT = Locale.forLanguageTag("pt-PT")

fun shortDate(t: Long): String = SimpleDateFormat("d MMM", PT).format(t)

/** "Gastas cerca de 4 por semana. Sugestão: mínimo 4 [Usar]" once there's enough history. */
@Composable
fun StockSuggestion(vm: AppViewModel, item: Item) {
    val p = LocalPalette.current
    val now = System.currentTimeMillis()
    val s = suggestStock(item, now) ?: return
    val rate = usePerWeek(item.used, now) ?: return
    if (s == item.minStock) return
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).background(p.bg, RoundedCornerShape(12.dp)).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Gastas cerca de ${"%.1f".format(PT, rate).removeSuffix(",0")} por semana. Sugestão: mínimo $s.",
            color = p.ink, fontSize = 14.sp, modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { vm.setMin(item, s) }) { Text("Usar") }
    }
}

/** Price over time per market, as small line charts with the current, lowest and highest price. */
@Composable
fun PriceHistory(item: Item, markets: List<Market>) {
    val p = LocalPalette.current
    val byMarket = item.history.groupBy { it.market }.filter { it.value.size >= 2 }
    if (byMarket.isEmpty()) return
    SectionLabel("Histórico de preços", Modifier.padding(top = 18.dp, bottom = 6.dp))
    for ((mId, pts) in byMarket) {
        val m = markets.firstOrNull { it.id == mId }
        val color = m?.let { Color(it.color) } ?: p.act
        val lo = pts.minOf { it.price }
        val hi = pts.maxOf { it.price }
        Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(9.dp).background(color, RoundedCornerShape(3.dp)))
                Text(m?.name ?: mId, color = p.ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text("agora ${eur(pts.last().price)} · mín. ${eur(lo)} · máx. ${eur(hi)}", color = p.muted, fontSize = 12.sp)
            }
            val line = p.line
            Canvas(
                Modifier.fillMaxWidth().height(56.dp).padding(top = 6.dp)
                    .semantics { contentDescription = "Preço no ${m?.name ?: mId} de ${eur(pts.first().price)} a ${eur(pts.last().price)}" },
            ) {
                val t0 = pts.first().at
                val span = (pts.last().at - t0).coerceAtLeast(1)
                val range = (hi - lo).takeIf { it > 0.001 } ?: 1.0
                fun x(t: Long) = (t - t0) / span.toFloat() * size.width
                fun y(v: Double) = size.height - 4f - ((v - lo) / range).toFloat() * (size.height - 8f)
                drawLine(line, Offset(0f, size.height - 1), Offset(size.width, size.height - 1), strokeWidth = 2f)
                // Prices hold until they change: draw steps, not slopes.
                val path = Path().apply {
                    moveTo(x(pts[0].at), y(pts[0].price))
                    for (i in 1 until pts.size) { lineTo(x(pts[i].at), y(pts[i - 1].price)); lineTo(x(pts[i].at), y(pts[i].price)) }
                    lineTo(size.width, y(pts.last().price))
                }
                drawPath(path, color, style = Stroke(width = 5f))
                drawCircle(color, 8f, Offset(size.width - 4f, y(pts.last().price)))
            }
        }
    }
}

/** The last purchases of the item: when, where, how many and what a pack cost. */
@Composable
fun Purchases(item: Item, markets: List<Market>) {
    val p = LocalPalette.current
    if (item.bought.isEmpty()) return
    SectionLabel("Últimas compras", Modifier.padding(top = 18.dp, bottom = 6.dp))
    for (b in item.bought.takeLast(6).reversed()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val where = markets.firstOrNull { it.id == b.market }?.name
            Text(shortDate(b.at) + if (where != null) " · $where" else "", color = p.ink, modifier = Modifier.weight(1f))
            Text(if (b.price != null) "${b.qty} × ${eur(b.price)}" else "${b.qty} un.", color = p.muted, fontSize = 14.sp)
        }
    }
}

/** What was spent each month, by market, from the purchases recorded on the items. */
@Composable
fun Spending(items: List<Item>, markets: List<Market>) {
    val p = LocalPalette.current
    val months = androidx.compose.runtime.remember(items) { pt.felipe.compras.logic.spending(items).take(12) }
    if (months.none { it.total > 0 }) {
        Text("Ainda não há compras com preço. Aparecem aqui quando leres um talão ou terminares compras num mercado.", color = p.muted, fontSize = 14.sp)
        return
    }
    val top = months.maxOf { it.total }.coerceAtLeast(0.01)
    for (m in months) {
        val (y, mo) = m.month.split("-").map { it.toInt() }
        val title = java.time.YearMonth.of(y, mo).format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", PT))
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title.replaceFirstChar { it.uppercase() }, color = p.ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(eur(m.total), color = p.ink, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).height(8.dp)) {
            for ((id, v) in m.byMarket) if (v > 0) {
                val c = markets.firstOrNull { it.id == id }?.let { Color(it.color) } ?: p.muted
                Box(Modifier.weight((v / top).toFloat()).height(8.dp).padding(end = 2.dp).background(c, RoundedCornerShape(3.dp)))
            }
            val rest = (1 - m.total / top).toFloat()
            if (rest > 0.001f) Box(Modifier.weight(rest))
        }
        Text(
            m.byMarket.joinToString(" · ") { (id, v) -> (markets.firstOrNull { it.id == id }?.name ?: "Outro") + " " + eur(v) } +
                if (m.unpriced > 0) " · ${m.unpriced} sem preço" else "",
            color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp),
        )
    }
}
