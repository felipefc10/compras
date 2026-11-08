// Pure list logic (no React), shared by the app and the tests.
import { CATEGORIES } from './seed.js';
import { priceAt, bestMarket } from './prices.js';

// Which open items show for a market view (marketId = null means "Todos").
export function groupItems(items, marketId) {
  const open = items.filter((i) => i.onList && !i.inCart);
  const main = [], elsewhere = [];
  let hidden = 0;
  for (const it of open) {
    const ms = it.markets || [];
    if (!marketId || !ms.length) { main.push(it); continue; }
    if (!ms.includes(marketId)) { hidden++; continue; }
    if (it.preferred && it.preferred !== marketId && ms.includes(it.preferred)) elsewhere.push(it);
    else main.push(it);
  }
  const byName = (a, b) => a.name.localeCompare(b.name, 'pt');
  const cats = new Map();
  for (const it of [...main].sort(byName)) {
    const c = CATEGORIES.includes(it.category) ? it.category : 'Outros';
    if (!cats.has(c)) cats.set(c, []);
    cats.get(c).push(it);
  }
  const sections = CATEGORIES.filter((c) => cats.has(c)).map((c) => [c, cats.get(c)]);
  const cart = items.filter((i) => i.onList && i.inCart).sort((a, b) => (b.cartAt || 0) - (a.cartAt || 0));
  return { sections, elsewhere: elsewhere.sort(byName), hidden, cart, mainCount: main.length };
}

// Price to show on a row: the market's price in a market view; otherwise the
// preferred market's price, else the cheapest market. `m` is the market shown.
export function displayPrice(item, marketId) {
  if (marketId) {
    const p = priceAt(item, marketId);
    return p ? { ...p, m: null } : null;
  }
  if (item.preferred) {
    const p = priceAt(item, item.preferred);
    if (p) return { ...p, m: item.preferred };
  }
  const b = bestMarket(item);
  return b ? { ...b.p, m: b.m } : null;
}

export function qtyNumber(qty) {
  const n = parseFloat(String(qty || '').replace(',', '.'));
  return n > 0 && n < 100 ? n : 1;
}

export function listTotal(sections, marketId) {
  let sum = 0, priced = 0;
  for (const [, list] of sections) for (const it of list) {
    const p = displayPrice(it, marketId);
    if (p) { sum += p.price * qtyNumber(it.qty); priced++; }
  }
  return { sum: Math.round(sum * 100) / 100, priced };
}
