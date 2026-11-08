// Price logic. Each item keeps, per market, either a set of chosen products ("pick")
// or a rule to take the cheapest per kg/L for a search term ("cheapest"), plus an optional manual price.
import { searchStore, productPrice } from './api.js';
import { nameKey } from './seed.js';

export const STALE_MS = 20 * 60 * 60 * 1000;

export function entryFor(item, marketId) {
  return item.products?.[marketId] || null;
}

// Best price for an item at one market: { price, unitPrice, unit, product, promo, manual }
export function priceAt(item, marketId) {
  const e = entryFor(item, marketId);
  if (!e) return null;
  let candidates = [];
  if (e.mode === 'cheapest' && e.best) candidates = [e.best];
  else if (e.picks?.length) candidates = e.picks.filter((p) => p.price != null && p.available !== false);
  if (candidates.length) {
    const best = candidates.reduce((a, b) => (b.price < a.price ? b : a));
    return { price: best.price, unitPrice: best.unitPrice, unit: best.unit, product: best, promo: !!best.promo, manual: false };
  }
  if (e.manual != null && e.manual !== '') return { price: Number(e.manual), manual: true, product: null };
  return null;
}

// Cheapest market among the item's markets (or among all priced markets if none set).
export function bestMarket(item) {
  const ids = item.markets?.length ? item.markets : Object.keys(item.products || {});
  let best = null;
  for (const m of ids) {
    const p = priceAt(item, m);
    if (p && (!best || p.price < best.p.price)) best = { m, p };
  }
  return best;
}

export function needsRefresh(item, marketId, now = Date.now()) {
  const e = entryFor(item, marketId);
  if (!e) return false;
  const has = e.mode === 'cheapest' ? !!e.term : e.picks?.length;
  return has && (!e.checkedAt || now - e.checkedAt > STALE_MS);
}

export function matchesFilter(p, filter) {
  // "meio gordo -chocolate": every plain word must appear, every "-word" must not.
  const terms = String(filter || '').trim().split(/\s+/).filter(Boolean)
    .map((t) => ({ not: t.startsWith('-'), w: nameKey(t.replace(/^-+/, '')) }))
    .filter((t) => t.w);
  if (!terms.length) return true;
  const hay = nameKey(`${p.name} ${p.brand || ''} ${p.size || ''}`);
  return terms.every(({ not, w }) => (not ? !hay.includes(w) : hay.includes(w)));
}

export function cheapestOf(results, filter) {
  const ok = results.filter((p) => matchesFilter(p, filter));
  if (!ok.length) return null;
  const score = (p) => (p.unitPrice != null ? p.unitPrice : p.price);
  return ok.reduce((a, b) => (score(b) < score(a) ? b : a));
}

// Returns the updated entry for one market.
export async function refreshEntry(entry, marketId) {
  const now = Date.now();
  if (entry.mode === 'cheapest') {
    const results = await searchStore(marketId, entry.term);
    return { ...entry, best: cheapestOf(results, entry.filter), checkedAt: now };
  }
  const picks = await Promise.all(
    (entry.picks || []).map(async (p) => {
      try {
        const r = await productPrice(p.url);
        // Pack size in kg/L/un never changes, so derive it once and recompute €/unit from it.
        const qty = p.qty ?? (p.price && p.unitPrice ? p.price / p.unitPrice : null);
        return {
          ...p,
          qty,
          price: r.price,
          available: r.available,
          unitPrice: qty ? Math.round((r.price / qty) * 100) / 100 : p.unitPrice,
          promo: r.price < (p.price ?? Infinity) ? true : p.promo && r.price <= p.price,
        };
      } catch {
        return p;
      }
    }),
  );
  return { ...entry, picks, checkedAt: now };
}

export const eur = (n) =>
  n == null ? '' : n.toLocaleString('pt-PT', { minimumFractionDigits: 2, maximumFractionDigits: 2 }) + ' €';
