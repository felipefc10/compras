import { describe, it, expect, vi, beforeEach } from 'vitest';
import { groupItems, displayPrice, listTotal, qtyNumber } from '../src/logic.js';
import { priceAt, bestMarket, cheapestOf, matchesFilter, needsRefresh, STALE_MS } from '../src/prices.js';
import { seedItems, CATEGORIES, nameKey } from '../src/seed.js';

let n = 0;
const item = (o = {}) => ({
  id: `t${++n}`, name: o.name || `Item ${n}`, category: 'Mercearia', markets: [], preferred: null,
  products: {}, onList: true, inCart: false, qty: '', ...o,
});
const pick = (price, extra = {}) => ({ mode: 'pick', picks: [{ id: 'p', name: 'X', price, ...extra }], checkedAt: Date.now() });

describe('which items show in each market', () => {
  const anywhere = item({ name: 'Anywhere' });
  const onlyCnt = item({ name: 'Only CNT', markets: ['continente'] });
  const both = item({ name: 'Both, prefers PD', markets: ['continente', 'pingodoce'], preferred: 'pingodoce' });
  const bought = item({ name: 'Bought', onList: false });
  const inCart = item({ name: 'In cart', inCart: true, markets: ['pingodoce'] });
  const all = [anywhere, onlyCnt, both, bought, inCart];
  const names = (g) => g.sections.flatMap(([, l]) => l.map((i) => i.name));

  it('"Todos" shows every open item', () => {
    const g = groupItems(all, null);
    expect(names(g).sort()).toEqual(['Anywhere', 'Both, prefers PD', 'Only CNT']);
    expect(g.hidden).toBe(0);
    expect(g.cart.map((i) => i.name)).toEqual(['In cart']);
  });

  it('a market shows its items, unassigned items, and moves items preferred elsewhere down', () => {
    const g = groupItems(all, 'continente');
    expect(names(g).sort()).toEqual(['Anywhere', 'Only CNT']);
    expect(g.elsewhere.map((i) => i.name)).toEqual(['Both, prefers PD']);
    expect(g.hidden).toBe(0);
  });

  it('the preferred market shows the item normally; other markets hide it', () => {
    expect(names(groupItems(all, 'pingodoce'))).toContain('Both, prefers PD');
    const g = groupItems(all, 'mercadona');
    expect(names(g)).toEqual(['Anywhere']);
    expect(g.hidden).toBe(2);
  });

  it('a preferred market that was later unticked is ignored', () => {
    const stale = item({ name: 'Stale', markets: ['continente'], preferred: 'pingodoce' });
    expect(names(groupItems([stale], 'continente'))).toEqual(['Stale']);
  });

  it('cart items never appear in the main list, whatever the market', () => {
    expect(names(groupItems(all, 'pingodoce'))).not.toContain('In cart');
  });

  it('unknown categories fall into "Outros"; sections follow the aisle order', () => {
    const g = groupItems([item({ category: 'Weird' }), item({ category: 'Bebidas' }), item({ category: 'Padaria' })], null);
    const order = g.sections.map(([c]) => c);
    expect(order).toEqual(['Padaria', 'Bebidas', 'Outros']);
    expect(order.every((c) => CATEGORIES.includes(c))).toBe(true);
  });
});

describe('prices', () => {
  it('uses the cheapest available pick and skips sold-out ones', () => {
    const it = item({ products: { continente: { mode: 'pick', picks: [
      { id: 'a', price: 1.5 }, { id: 'b', price: 0.9, available: false }, { id: 'c', price: 1.2 },
    ] } } });
    expect(priceAt(it, 'continente').price).toBe(1.2);
  });

  it('falls back to a manual price; a picked product wins over it', () => {
    expect(priceAt(item({ products: { mercadona: { manual: 1.29 } } }), 'mercadona')).toMatchObject({ price: 1.29, manual: true });
    expect(priceAt(item({ products: { continente: { ...pick(2), manual: 9 } } }), 'continente').price).toBe(2);
    expect(priceAt(item(), 'continente')).toBeNull();
  });

  it('row price: market price in a market view, else preferred, else cheapest', () => {
    const it = item({ markets: ['continente', 'pingodoce'], products: { continente: pick(3), pingodoce: pick(2) } });
    expect(displayPrice(it, 'continente')).toMatchObject({ price: 3, m: null });
    expect(displayPrice(it, null)).toMatchObject({ price: 2, m: 'pingodoce' });
    expect(displayPrice({ ...it, preferred: 'continente' }, null)).toMatchObject({ price: 3, m: 'continente' });
    expect(bestMarket(it).m).toBe('pingodoce');
  });

  it('total multiplies by quantity and counts only priced items', () => {
    const a = item({ qty: '2', products: { continente: pick(1.29) } });
    const b = item({ qty: '1,5 kg', products: { continente: pick(2) } });
    const c = item();
    const t = listTotal(groupItems([a, b, c], 'continente').sections, 'continente');
    expect(t).toEqual({ sum: 5.58, priced: 2 });
    expect(qtyNumber('')).toBe(1);
    expect(qtyNumber('abc')).toBe(1);
    expect(qtyNumber('500')).toBe(1); // "500 g" is a size, not 500 units
  });

  it('"o mais barato" compares price per kg/L and honours word filters', () => {
    const results = [
      { name: 'Leite Meio Gordo 6x1L', brand: 'Mimosa', size: '6 x 1 lt', price: 6, unitPrice: 1 },
      { name: 'Leite Meio Gordo 1L', brand: 'Continente', size: '1 lt', price: 0.85, unitPrice: 0.85 },
      { name: 'Leite Chocolate 1L', brand: 'Agros', size: '1 lt', price: 0.7, unitPrice: 0.7 },
    ];
    expect(cheapestOf(results, '').name).toBe('Leite Chocolate 1L');
    expect(cheapestOf(results, 'meio gordo').name).toBe('Leite Meio Gordo 1L');
    expect(cheapestOf(results, '-chocolate').name).toBe('Leite Meio Gordo 1L');
    expect(cheapestOf(results, 'mimosa').brand).toBe('Mimosa');
    expect(cheapestOf(results, 'inexistente')).toBeNull();
    expect(matchesFilter(results[0], 'GORDO')).toBe(true); // case and accents ignored
  });

  it('refreshes only stale entries that have something to check', () => {
    const now = Date.now();
    expect(needsRefresh(item({ products: { continente: { ...pick(1), checkedAt: now } } }), 'continente', now)).toBe(false);
    expect(needsRefresh(item({ products: { continente: { ...pick(1), checkedAt: now - STALE_MS - 1 } } }), 'continente', now)).toBe(true);
    expect(needsRefresh(item({ products: { mercadona: { manual: 1 } } }), 'mercadona', now)).toBeFalsy();
  });
});

describe('daily price refresh', () => {
  beforeEach(() => vi.resetModules());

  it('updates price and recomputes €/kg from the pack size', async () => {
    vi.doMock('../src/api.js', () => ({ productPrice: async () => ({ price: 3.25, available: true }), searchStore: async () => [] }));
    const { refreshEntry } = await import('../src/prices.js');
    const entry = { mode: 'pick', picks: [{ id: 'a', url: 'u', price: 2.99, unitPrice: 6.5 }] }; // 0.46 kg
    const out = await refreshEntry(entry, 'continente');
    expect(out.picks[0].price).toBe(3.25);
    expect(out.picks[0].unitPrice).toBe(7.07);
    expect(out.checkedAt).toBeGreaterThan(0);
    // a second refresh keeps using the same pack size (no drift)
    const again = await refreshEntry({ ...out, picks: [{ ...out.picks[0], price: 2.99 }] }, 'continente');
    expect(again.picks[0].unitPrice).toBe(7.07);
  });

  it('keeps the old price when the store is unreachable', async () => {
    vi.doMock('../src/api.js', () => ({ productPrice: async () => { throw new Error('offline'); }, searchStore: async () => [] }));
    const { refreshEntry } = await import('../src/prices.js');
    const out = await refreshEntry({ mode: 'pick', picks: [{ id: 'a', url: 'u', price: 2 }] }, 'continente');
    expect(out.picks[0].price).toBe(2);
  });
});

describe('seed data from Keep', () => {
  const items = seedItems();
  it('has no duplicate names', () => {
    const keys = items.map((i) => i.nameKey);
    expect(new Set(keys).size).toBe(keys.length);
  });
  it('uses only known categories and consistent preferred markets', () => {
    for (const i of items) {
      expect(CATEGORIES).toContain(i.category);
      if (i.preferred) expect(i.markets).toContain(i.preferred);
    }
  });
  it('puts the 11 open Keep items on the list', () => {
    expect(items.filter((i) => i.onList).length).toBe(11);
  });
  it('matches names ignoring case and accents', () => {
    expect(nameKey('  Açúcar ')).toBe(nameKey('acucar'));
  });
});
