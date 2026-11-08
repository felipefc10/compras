// Store search + price lookup for Portuguese supermarkets.
// Used by the Cloudflare Pages Functions (functions/api/*) and the Vite dev server.
// All three stores run Salesforce Commerce Cloud, so the markup is similar but not identical.

const UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36';

export const STORES = {
  continente: {
    host: 'www.continente.pt',
    searchUrl: (q) => `https://www.continente.pt/pesquisa/?q=${encodeURIComponent(q)}`,
    parse: parseContinente,
  },
  pingodoce: {
    host: 'www.pingodoce.pt',
    searchUrl: (q) =>
      `https://www.pingodoce.pt/on/demandware.store/Sites-pingo-doce-Site/default/Search-Show?q=${encodeURIComponent(q)}`,
    parse: parsePingoDoce,
  },
  auchan: {
    host: 'www.auchan.pt',
    searchUrl: (q) => `https://www.auchan.pt/pt/pesquisa?q=${encodeURIComponent(q)}`,
    parse: parseAuchan,
  },
};

const ENTITIES = {
  quot: '"', amp: '&', lt: '<', gt: '>', apos: "'", nbsp: ' ', euro: '€', ordm: 'º', ordf: 'ª', deg: '°',
  aacute: 'á', agrave: 'à', acirc: 'â', atilde: 'ã', auml: 'ä', ccedil: 'ç', eacute: 'é', egrave: 'è',
  ecirc: 'ê', iacute: 'í', oacute: 'ó', ocirc: 'ô', otilde: 'õ', uacute: 'ú', uuml: 'ü', ntilde: 'ñ',
  Aacute: 'Á', Agrave: 'À', Acirc: 'Â', Atilde: 'Ã', Ccedil: 'Ç', Eacute: 'É', Ecirc: 'Ê', Iacute: 'Í',
  Oacute: 'Ó', Ocirc: 'Ô', Otilde: 'Õ', Uacute: 'Ú', reg: '®', trade: '™', copy: '©',
};

export function decode(s = '') {
  return s.replace(/&(#x[0-9a-f]+|#\d+|[a-z]+);/gi, (m, e) => {
    if (e[0] === '#') {
      const n = e[1] === 'x' || e[1] === 'X' ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10);
      return Number.isFinite(n) ? String.fromCodePoint(n) : m;
    }
    return ENTITIES[e] ?? m;
  });
}

const clean = (s) => decode(String(s ?? '').replace(/<[^>]*>/g, ' ')).replace(/\s+/g, ' ').trim();
const attr = (html, name) => {
  const m = html.match(new RegExp(`${name}=(["'])([\\s\\S]*?)\\1`));
  return m ? decode(m[2]) : '';
};
const json = (s) => {
  try { return JSON.parse(s); } catch { return null; }
};
const num = (s) => {
  if (s == null) return null;
  const m = String(s).replace(/\s/g, '').match(/(\d+(?:[.,]\d+)?)/);
  return m ? parseFloat(m[1].replace(',', '.')) : null;
};

// "6,33€/kg" | "1.75 €/Kg" | "0.46 Kg | 10,41 €/Kg"  -> { unitPrice: 6.33, unit: 'kg' }
export function parseUnit(text) {
  const t = clean(text);
  const m = t.match(/(\d+(?:[.,]\d+)?)\s*€\s*\/\s*([a-zA-Z]+)/);
  if (!m) return { unitPrice: null, unit: null };
  return { unitPrice: parseFloat(m[1].replace(',', '.')), unit: m[2].toLowerCase() };
}

// Title-case shouty names like "KETCHUP AUCHAN TOP DOWN 560G"
function tidyName(s) {
  if (s !== s.toUpperCase()) return s;
  const small = new Set(['de', 'da', 'do', 'das', 'dos', 'e', 'com', 'sem', 'em', 'a', 'o', 'para']);
  return s
    .toLowerCase()
    .split(' ')
    .map((w, i) => (/\d/.test(w) ? w : i > 0 && small.has(w) ? w : w.charAt(0).toUpperCase() + w.slice(1)))
    .join(' ');
}

function sizeFromName(name) {
  const m = name.match(/(\d+(?:[.,]\d+)?\s?(?:x\s?\d+(?:[.,]\d+)?\s?)?(?:kg|g|gr|ml|cl|l|lt|un|unid)\b)/i);
  return m ? m[1] : '';
}

function chunks(html, marker) {
  const parts = html.split(marker);
  parts.shift();
  return parts;
}

function parseContinente(html) {
  return chunks(html, 'class="product-tile col-product-tile').map((t) => {
    const info = json(attr(t, 'data-product-tile-impression')) || {};
    const href = (t.match(/href="(https:\/\/www\.continente\.pt\/produto\/[^"]+)"/) || [])[1] || '';
    const img = (t.match(/class="ct-tile-image[^"]*"[^>]*data-src="([^"]+)"/) || [])[1] || '';
    const size = clean((t.match(/class="pwc-tile--quantity[^"]*">([\s\S]*?)<\/p>/) || [])[1]);
    const unitTxt = (t.match(/class="pwc-tile--price-secondary[^"]*">([\s\S]*?)<\/div>/) || [])[1];
    const listTxt = (t.match(/class="list[^"]*">([\s\S]*?)<\/div>/) || [])[1];
    const listPrice = listTxt ? num(clean(listTxt).replace(/PVPR/i, '')) : null;
    const price = typeof info.price === 'number' ? info.price : num(info.price);
    return {
      id: String(info.id || ''),
      name: clean(info.name),
      brand: clean(info.brand),
      size,
      price,
      promo: listPrice != null && price != null && listPrice > price,
      ...parseUnit(unitTxt),
      url: href,
      image: decode(img),
    };
  });
}

function parsePingoDoce(html) {
  return chunks(html, 'class="product-tile-pd"').map((t) => {
    const info = (json(attr(t, 'data-gtm-info')) || {}).items?.[0] || {};
    const href = (t.match(/class="product-name-link">\s*<a href="([^"]+)"/) || [])[1] || '';
    const img = (t.match(/class="product-tile-component-image"[^>]*src="([^"]+)"/) || [])[1] ||
      (t.match(/<img[^>]*src="([^"]+)"[^>]*class="product-tile-component-image"/) || [])[1] || '';
    const unitTxt = clean((t.match(/class="product-unit">([\s\S]*?)<\/div>/) || [])[1]);
    const name = clean(info.item_name);
    const brand = clean(info.item_brand);
    return {
      id: String(info.item_id || ''),
      name: brand && !name.toLowerCase().includes(brand.toLowerCase()) ? `${name} ${brand}` : name,
      brand,
      size: unitTxt.split('|')[0].trim(),
      price: num(info.price),
      promo: Number(info.discount) > 0,
      ...parseUnit(unitTxt),
      url: href ? new URL(href, 'https://www.pingodoce.pt').href : '',
      image: decode(img),
    };
  });
}

function parseAuchan(html) {
  return chunks(html, 'class="product-tile auc-product-tile').map((t) => {
    const info = json(attr(t, 'data-gtm')) || {};
    const urls = json(attr(t, 'data-urls')) || {};
    const img = (t.match(/class="tile-image[^"]*"/) && (t.match(/<img[^>]*data-src="([^"]+)"/) || [])[1]) || '';
    const unitTxt = (t.match(/class="auc-measures--price-per-unit">([\s\S]*?)<\/span>/) || [])[1];
    const name = tidyName(clean(info.name));
    return {
      id: String(info.id || ''),
      name,
      brand: tidyName(clean(info.brand)),
      size: sizeFromName(name),
      price: num(info.price),
      promo: /auc-price__promotion__label/.test(t),
      ...parseUnit(unitTxt),
      url: urls.absoluteProductUrl || '',
      image: decode(img),
    };
  });
}

async function get(url) {
  const res = await fetch(url, {
    headers: { 'User-Agent': UA, 'Accept-Language': 'pt-PT,pt;q=0.9', Accept: 'text/html' },
    redirect: 'follow',
  });
  if (!res.ok) throw new Error(`HTTP ${res.status} from ${new URL(url).host}`);
  return res.text();
}

export async function search(store, q) {
  const s = STORES[store];
  if (!s) throw new Error(`Unknown store: ${store}`);
  const html = await get(s.searchUrl(q));
  return s
    .parse(html)
    .filter((p) => p.id && p.name && p.price != null)
    .slice(0, 30);
}

// Current price of one product page. Only known store hosts are allowed (no open proxy).
export async function price(url) {
  const u = new URL(url);
  const store = Object.keys(STORES).find((k) => STORES[k].host === u.host);
  if (!store) throw new Error(`Host not allowed: ${u.host}`);
  const html = await get(u.href);
  let p = null;
  for (const m of html.matchAll(/<script type="application\/ld\+json">([\s\S]*?)<\/script>/g)) {
    const data = json(m[1].trim());
    const list = Array.isArray(data) ? data : [data];
    for (const d of list) {
      if (d && d['@type'] === 'Product') {
        const offers = Array.isArray(d.offers) ? d.offers[0] : d.offers;
        p = num(offers?.price ?? offers?.lowPrice);
      }
    }
    if (p != null) break;
  }
  if (p == null) p = num((html.match(/class="value" content="([0-9.]+)"/) || [])[1]);
  if (p == null) throw new Error('Price not found on page');
  const available = !/Indispon[ií]vel<\/span>\s*<\/div>\s*<\/div>\s*<div class="pwc-price-wrap/.test(html);
  return { store, price: p, available };
}
