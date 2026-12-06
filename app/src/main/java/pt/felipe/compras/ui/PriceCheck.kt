package pt.felipe.compras.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Market
import pt.felipe.compras.logic.eur
import pt.felipe.compras.logic.genericName
import pt.felipe.compras.logic.likelySameItem
import pt.felipe.compras.logic.priceAt

/**
 * "Ver preços" (scan with no store chosen): the scanned product's price at every store, the cheapest marked,
 * and one tap to put it on the list with each store that sells it already filled in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PriceCheckSheet(vm: AppViewModel, ean: String, items: List<Item>, markets: List<Market>, onClose: () -> Unit) {
    val p = LocalPalette.current
    var check by remember { mutableStateOf<AppViewModel.PriceCheck?>(null) }
    LaunchedEffect(ean) { check = vm.priceCheck(ean) }
    val c = check
    // The item as it is now (it may change while the sheet is open).
    val item = c?.item?.let { i -> items.firstOrNull { it.id == i.id } }
    val same = remember(c, items) { if (c?.item == null) c?.product?.let { likelySameItem(items, it.name, it.brand) } else null }
    var name by remember(c) { mutableStateOf(c?.product?.let { genericName(it.name, it.brand) } ?: "") }
    var sent by remember { mutableStateOf(false) }

    // Price per market: today's from the store, else the one saved on the item (stores without online prices).
    val rows = markets.map { m ->
        val live = c?.found?.firstOrNull { it.first.id == m.id }?.second
        val saved = item?.let { priceAt(it, m.id) }
        val unit = if (live?.price != null) pt.felipe.compras.logic.perUnit(live) else saved?.let { pt.felipe.compras.logic.perUnit(it) }
        Row4(m, live?.price ?: saved?.price, live?.promo == true, unit)
    }
    // Cheapest by €/kg when every store has one (pack sizes differ between stores), else by shelf price.
    val priced = rows.filter { it.price != null }
    val best = pt.felipe.compras.logic.cheapest(priced.map { it.price!! to it.unit })?.takeIf { priced.size > 1 }
    val bestId = best?.let { priced[it.index].m.id }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("PREÇOS", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink)
            Spacer(Modifier.height(8.dp))
            when {
                c == null -> Text("A procurar nas lojas…", color = p.muted, fontSize = 14.sp)
                c.product != null -> ProductCard(c.product.copy(price = null))
                else -> Text("Código $ean — as lojas não o conhecem.", color = p.muted, fontSize = 14.sp)
            }
            if (item != null) Text(
                "É o teu item ${item.name}" + (item.stock?.let { " · $it em casa" } ?: "") + if (item.onList) " · na lista" else "",
                color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp),
            )

            if (c != null) {
                SectionLabel("Em cada loja", Modifier.padding(top = 16.dp, bottom = 4.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, p.line, RoundedCornerShape(12.dp))) {
                    rows.forEachIndexed { i, (m, price, promo, unit) ->
                        if (i > 0) HorizontalDivider(color = p.line)
                        val isBest = m.id == bestId
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).background(if (isBest) p.ok.copy(alpha = 0.12f) else Color.Transparent).padding(horizontal = 14.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(m.color)))
                            Column(Modifier.weight(1f)) {
                                Text(m.name, color = p.ink, fontWeight = FontWeight.Medium)
                                if (isBest) BestStamp(if (best!!.perUnitWins) "Mais barato ${pt.felipe.compras.logic.perUnitPhrase(unit)}" else "Mais barato")
                            }
                            when {
                                price != null -> {
                                    if (promo) Text("promo", color = p.tag, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(eur(price), color = p.ink, fontWeight = FontWeight.ExtraBold, fontFamily = Display, fontSize = 18.sp)
                                        if (unit != null) Text(
                                            pt.felipe.compras.logic.perUnitText(unit), fontSize = 12.sp,
                                            color = if (isBest && best!!.byUnit) p.ok else p.muted, fontWeight = if (isBest && best!!.byUnit) FontWeight.Bold else FontWeight.Normal,
                                        )
                                    }
                                }
                                m.online -> Text("não encontrado", color = p.muted, fontSize = 14.sp)
                                else -> Text("sem preço online", color = p.muted, fontSize = 14.sp)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                if (item != null) {
                    val already = item.onList && !item.inCart
                    PrimaryButton(if (already) "Já está na lista" else "Adicionar à lista", enabled = !already && !sent, modifier = Modifier.fillMaxWidth()) {
                        sent = true; vm.addFromPriceCheck(c, item, item.name); onClose()
                    }
                } else {
                    same?.let { s ->
                        // Another brand of something you already have: it joins that item instead of making a second one.
                        PrimaryButton("Adicionar como ${s.name}", enabled = !sent, modifier = Modifier.fillMaxWidth()) {
                            sent = true; vm.addFromPriceCheck(c, s, s.name); onClose()
                        }
                        Text("Outra marca do mesmo item: conta junto, e as lojas ficam escolhidas.", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(if (same != null) "Ou item novo" else "Nome do item") }, colors = fieldColors(), modifier = Modifier.weight(1f))
                        PrimaryButton("Adicionar", small = true, enabled = name.isNotBlank() && !sent) {
                            sent = true; vm.addFromPriceCheck(c, null, name); onClose()
                        }
                    }
                }
            }
            GhostButton("Fechar", Modifier.fillMaxWidth().padding(top = 12.dp)) { onClose() }
        }
    }
}

private data class Row4(val m: Market, val price: Double?, val promo: Boolean, val unit: pt.felipe.compras.logic.PerUnit?)
