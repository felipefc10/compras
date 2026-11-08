import { describe, it, expect, vi, afterEach } from 'vitest';
import { readFileSync } from 'node:fs';
import { STORES, parseUnit, decode, price, search } from '../shared/stores.js';

const fx = (f) => readFileSync(new URL(`./fixtures/${f}`, import.meta.url), 'utf8');

describe('store search parsers (real page markup)', () => {
  for (const store of ['continente', 'pingodoce', 'auchan']) {
    it(`${store}: every product has id, name, price and a product link on the store`, () => {
      const products = STORES[store].parse(fx(`${store}-search.html`));
      expect(products.length).toBe(3);
      for (const p of products) {
        expect(p.id).toMatch(/^\d+$/);
        expect(p.name.length).toBeGreaterThan(3);
        expect(p.name).not.toMatch(/&[a-z]+;/); // entities decoded
        expect(p.price).toBeGreaterThan(0);
        expect(new URL(p.url).host).toBe(STORES[store].host);
        expect(p.image).toMatch(/^https:\/\//);
        expect(p.unitPrice).toBeGreaterThan(0);
        expect(p.unit).toMatch(/^(kg|l|lt|un|dz|ml)$/);
      }
    });
  }

  it('continente: reads brand, pack size and the €/kg line', () => {
    const [p] = STORES.continente.parse(fx('continente-search.html'));
    expect(p.brand).toBeTruthy();
    expect(p.size).toMatch(/\d/);
  });

  it('auchan: turns shouting names into readable ones', () => {
    const products = STORES.auchan.parse(fx('auchan-search.html'));
    for (const p of products) expect(p.name).not.toBe(p.name.toUpperCase());
  });
});

describe('helpers', () => {
  it('parses €/unit in the three store formats', () => {
    expect(parseUnit('6,33€/kg')).toEqual({ unitPrice: 6.33, unit: 'kg' });
    expect(parseUnit('1.75 &euro;/Kg')).toEqual({ unitPrice: 1.75, unit: 'kg' });
    expect(parseUnit('0.46 Kg | 10,41 €/Kg')).toEqual({ unitPrice: 10.41, unit: 'kg' });
    expect(parseUnit('sem preço')).toEqual({ unitPrice: null, unit: null });
  });
  it('decodes HTML entities used by the stores', () => {
    expect(decode('Redu&ccedil;&atilde;o &amp; &quot;Sal&quot; &#233;')).toBe('Redução & "Sal" é');
  });
});

describe('product price lookup', () => {
  afterEach(() => vi.unstubAllGlobals());
  const respond = (html) => vi.stubGlobal('fetch', vi.fn(async () => ({ ok: true, text: async () => html })));

  it('reads the JSON-LD offer price (Continente / Auchan)', async () => {
    respond('<script type="application/ld+json">{"@type":"Product","offers":{"price":"3.48"}}</script>');
    expect(await price('https://www.continente.pt/produto/x-1.html')).toMatchObject({ store: 'continente', price: 3.48 });
  });
  it('falls back to the price element (Pingo Doce)', async () => {
    respond(fx('pingodoce-product.html'));
    expect((await price('https://www.pingodoce.pt/home/produtos/x-483968.html')).price).toBeGreaterThan(0);
  });
  it('refuses hosts that are not supported stores', async () => {
    await expect(price('https://example.com/x')).rejects.toThrow(/not allowed/);
  });
  it('reports HTTP errors from a store', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => ({ ok: false, status: 403, text: async () => '' })));
    await expect(search('auchan', 'leite')).rejects.toThrow(/403/);
  });
  it('rejects unknown stores', async () => {
    await expect(search('lidl', 'leite')).rejects.toThrow(/Unknown store/);
  });
});
