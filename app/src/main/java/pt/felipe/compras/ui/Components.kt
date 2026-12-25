package pt.felipe.compras.ui

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Market
import pt.felipe.compras.logic.Price
import java.util.Locale
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/** Shelf-label outline: square right side, pointed left edge. */
private object TagShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val notch = with(density) { 8.dp.toPx() }
        val r = with(density) { 6.dp.toPx() }
        val p = Path().apply {
            moveTo(notch, 0f)
            lineTo(size.width - r, 0f)
            quadraticTo(size.width, 0f, size.width, r)
            lineTo(size.width, size.height - r)
            quadraticTo(size.width, size.height, size.width - r, size.height)
            lineTo(notch, size.height)
            lineTo(0f, size.height / 2)
            close()
        }
        return Outline.Generic(p)
    }
}

private fun money(v: Double) = String.format(Locale.forLanguageTag("pt-PT"), "%.2f", v)

@Composable
fun PriceTag(price: Price, market: Market? = null, small: Boolean = false, perUnitWins: Boolean = false) {
    val p = LocalPalette.current
    val bg = if (price.manual) p.tag.copy(alpha = 0.45f) else p.tag
    val (int, dec) = money(price.price).split(",").let { it[0] to it.getOrElse(1) { "00" } }
    Column(
        horizontalAlignment = Alignment.End,
        modifier = Modifier
            .widthIn(min = if (small) 52.dp else 64.dp)
            .background(bg, TagShape)
            .padding(start = if (small) 11.dp else 12.dp, end = if (small) 6.dp else 8.dp, top = 4.dp, bottom = 4.dp),
    ) {
        if (market != null && !small) Text(market.short, style = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, letterSpacing = 0.8.sp, color = p.tagInk.copy(alpha = 0.75f)))
        if (price.promo && !small) {
            Text(
                "PROMO",
                style = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 10.sp, letterSpacing = 0.8.sp, color = Color.White),
                modifier = Modifier.padding(bottom = 2.dp).background(p.danger, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        Row(verticalAlignment = Alignment.Top) {
            val big = if (small) 20.sp else 28.sp
            Text(int, style = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = big, lineHeight = big, color = p.tagInk))
            Text(",$dec", style = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = if (small) 13.sp else 16.sp, color = p.tagInk))
            Text("€", style = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = p.tagInk), modifier = Modifier.padding(start = 1.dp, top = 2.dp))
        }
        val unit = if (small) null else pt.felipe.compras.logic.perUnit(price)
        if (unit != null) {
            // When the €/kg is what made this store the cheapest, it is printed reversed, like a shelf label's offer.
            Text(
                "${money(unit.value)} €/${unit.unit}",
                style = TextStyle(fontFamily = Display, fontWeight = if (perUnitWins) FontWeight.ExtraBold else FontWeight.SemiBold, fontSize = 11.sp, color = if (perUnitWins) p.tag else p.tagInk.copy(alpha = 0.75f)),
                modifier = if (perUnitWins) Modifier.padding(top = 1.dp).background(p.tagInk, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp) else Modifier,
            )
        }
    }
}

@Composable
fun MarketBadges(item: Item, markets: List<Market>) {
    if (item.markets.isEmpty()) return
    val p = LocalPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 3.dp)) {
        for (id in item.markets) {
            val m = markets.firstOrNull { it.id == id } ?: continue
            val c = Color(m.color)
            val pref = item.preferred == id && item.markets.size > 1
            Text(
                m.short,
                style = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, letterSpacing = 0.6.sp, color = if (pref) Color.White else lerpInk(c, p.ink)),
                modifier = Modifier
                    .background(if (pref) c else Color.Transparent, RoundedCornerShape(4.dp))
                    .border(1.dp, c.copy(alpha = if (pref) 1f else 0.55f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
    }
}

private fun lerpInk(c: Color, ink: Color) = Color(
    red = c.red * 0.75f + ink.red * 0.25f, green = c.green * 0.75f + ink.green * 0.25f, blue = c.blue * 0.75f + ink.blue * 0.25f,
)

@Composable
fun CheckCircle(checked: Boolean) {
    val p = LocalPalette.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(26.dp)
            .background(if (checked) p.ok else Color.Transparent, CircleShape)
            .border(2.dp, if (checked) p.ok else p.muted, CircleShape),
    ) {
        if (checked) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

/** Green stamp on the cheapest store: "MAIS BARATO" or "MAIS BARATO AO KG". */
@Composable
fun BestStamp(text: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Text(
        text.uppercase(),
        style = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp, letterSpacing = 0.8.sp, color = p.ok),
        modifier = modifier.padding(top = 3.dp).border(1.dp, p.ok, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = 1.2.sp, color = LocalPalette.current.muted),
        modifier = modifier,
    )
}

/**
 * The items used to decide where rows sit. A tap that only moves a row (ticked into the cart, dropped below its
 * minimum) keeps the old placement for a moment, so a second tap lands on the same row; rows that appear or
 * disappear follow [items] at once. [shown] says whether an item has a row, [place] where the row sits.
 * The rows themselves are always drawn from the latest items.
 */
@Composable
fun settledItems(items: List<Item>, shown: (Item) -> Boolean, place: (Item) -> Any?): List<Item> {
    var held by remember { mutableStateOf(items) }
    val sameRows = held.size == items.size && held.indices.all { held[it].id == items[it].id && shown(held[it]) == shown(items[it]) }
    val moved = sameRows && held.indices.any { shown(items[it]) && place(held[it]) != place(items[it]) }
    if (!moved) {
        if (held !== items) SideEffect { held = items }
        return items
    }
    LaunchedEffect(items) { delay(1200); held = items }
    return held
}

/** [sink] goes on an empty focusable box at the top of a sheet, [touch] on the sheet's content. */
class QuietOpen(val sink: FocusRequester, val touch: Modifier)

/**
 * A sheet opens on its content, not on the keyboard: focus would otherwise follow from the field that opened
 * it. The window takes focus a moment after opening, so this is tried a few times, and it stops at the first
 * touch, so a field tapped straight away keeps its focus and its keyboard.
 */
@Composable
fun quietOpen(key: Any?): QuietOpen {
    val keyboard = LocalSoftwareKeyboardController.current
    val sink = remember { FocusRequester() }
    val touched = remember(key) { booleanArrayOf(false) }
    LaunchedEffect(key) {
        repeat(3) {
            delay(200)
            if (touched[0]) return@LaunchedEffect
            runCatching { sink.requestFocus() }
            keyboard?.hide()
        }
    }
    val touch = Modifier.pointerInput(key) {
        awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); touched[0] = true } }
    }
    return QuietOpen(sink, touch)
}

/** Type a count instead of tapping it up one by one. */
@Composable
fun NumberDialog(title: String, hint: String, current: Int, range: IntRange, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    val p = LocalPalette.current
    // Starts with the old number selected, so typing replaces it.
    var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(current.toString(), androidx.compose.ui.text.TextRange(0, current.toString().length))) }
    val text = field.text
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { delay(100); runCatching { focus.requestFocus() } }
    val value = text.toIntOrNull()?.takeIf { it in range }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(hint, color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp))
                androidx.compose.material3.OutlinedTextField(
                    field, { v -> field = v.copy(text = v.text.filter(Char::isDigit).take(3)) }, singleLine = true, colors = fieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { value?.let(onSave) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Quantidade" },
                )
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { value?.let(onSave) }, enabled = value != null) { Text("Guardar") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
