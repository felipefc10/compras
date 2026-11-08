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

/** "Gastas cerca de 4 por semana. Sugestão: mínimo 2, comprar até 6 [Usar]" once there's enough history. */
@Composable
fun StockSuggestion(vm: AppViewModel, item: Item) {
    val p = LocalPalette.current
    val now = System.currentTimeMillis()
    val s = suggestStock(item, now) ?: return
    val rate = usePerWeek(item.used, now) ?: return
    if (s.first == item.minStock && s.second == maxOf(item.buyTo, item.minStock)) return
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).background(p.bg, RoundedCornerShape(12.dp)).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Gastas cerca de ${"%.1f".format(PT, rate).removeSuffix(",0")} por semana. Sugestão: mínimo ${s.first}, comprar até ${s.second}.",
            color = p.ink, fontSize = 14.sp, modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { vm.setMinBuyTo(item, s.first, s.second) }) { Text("Usar") }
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
