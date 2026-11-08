import React, { useEffect, useMemo, useRef, useState, useCallback } from 'react';
import { Capacitor } from '@capacitor/core';
import { App as CapApp } from '@capacitor/app';
import { cloud, openRepo, savedListId } from './data.js';
import { CATEGORIES, nameKey } from './seed.js';
import { priceAt, bestMarket, needsRefresh, refreshEntry, eur } from './prices.js';
import { ONLINE_STORES } from './api.js';
import Onboarding from './Onboarding.jsx';
import ItemSheet from './ItemSheet.jsx';
import ProductPicker from './ProductPicker.jsx';
import Settings from './Settings.jsx';
import AddBar from './AddBar.jsx';
import { PriceTag, MarketBadges, Icon } from './ui.jsx';

const VIEW_KEY = 'compras:view';
const readView = () => { try { return localStorage.getItem(VIEW_KEY) || 'all'; } catch { return 'all'; } };

export default function App() {
  const [listId, setListId] = useState(savedListId());
  if (!listId) return <Onboarding onReady={setListId} />;
  return <ListApp key={listId} listId={listId} onLeave={() => setListId(null)} />;
}

function ListApp({ listId, onLeave }) {
  const repo = useMemo(() => openRepo(listId), [listId]);
  const [snap, setSnap] = useState(null);
  const [view, setViewRaw] = useState(readView);
  const [editing, setEditing] = useState(null); // item id
  const [picker, setPicker] = useState(null); // { itemId, marketId }
  const [settings, setSettings] = useState(false);
  const [toast, setToast] = useState(null);

  useEffect(() => repo.subscribe(setSnap), [repo]);

  const setView = (v) => { setViewRaw(v); try { localStorage.setItem(VIEW_KEY, v); } catch {} };
  const say = useCallback((msg, undo) => {
    setToast({ msg, undo, t: Date.now() });
  }, []);
  useEffect(() => {
    if (!toast) return;
    const t = setTimeout(() => setToast(null), 4500);
    return () => clearTimeout(t);
  }, [toast]);

  // Android back button closes the top sheet first.
  const layers = useRef({});
  layers.current = { picker, editing, settings };
  useEffect(() => {
    if (!Capacitor.isNativePlatform()) return;
    const h = CapApp.addListener('backButton', () => {
      const l = layers.current;
      if (l.picker) setPicker(null);
      else if (l.editing) setEditing(null);
      else if (l.settings) setSettings(false);
      else CapApp.minimizeApp();
    });
    return () => { h.then((x) => x.remove()); };
  }, []);

  const items = snap?.items || [];
  const markets = snap?.meta?.markets || [];
  const market = markets.find((m) => m.id === view) || null;
  const byId = useMemo(() => Object.fromEntries(items.map((i) => [i.id, i])), [items]);

  // ---- Background price refresh for items on the list ----
  const inFlight = useRef(new Set());
  useEffect(() => {
    const jobs = [];
    for (const it of items) {
      if (!it.onList) continue;
      for (const m of Object.keys(it.products || {})) {
        const key = `${it.id}:${m}`;
        if (ONLINE_STORES.includes(m) && needsRefresh(it, m) && !inFlight.current.has(key)) jobs.push([it.id, m, key]);
      }
    }
    if (!jobs.length) return;
    jobs.forEach(([, , k]) => inFlight.current.add(k));
    (async () => {
      const queue = [...jobs];
      const worker = async () => {
        while (queue.length) {
          const [id, m, key] = queue.shift();
          try {
            const cur = latest.current[id];
            if (!cur?.products?.[m]) continue;
            const entry = await refreshEntry(cur.products[m], m);
            const now = latest.current[id];
            if (now) await repo.patchItem(id, { products: { ...now.products, [m]: entry } });
          } catch {
            /* offline or store down: try again next time */
          } finally {
            setTimeout(() => inFlight.current.delete(key), 60_000);
          }
        }
      };
      await Promise.all([worker(), worker()]);
    })();
  }, [items, repo]);
  const latest = useRef({});
  latest.current = byId;

  // ---- Derived list for the current view ----
  const groups = useMemo(() => {
    const open = items.filter((i) => i.onList && !i.inCart);
    const main = [], elsewhere = [];
    let hidden = 0;
    for (const it of open) {
      const ms = it.markets || [];
      if (!market) { main.push(it); continue; }
      if (!ms.length) { main.push(it); continue; }
      if (!ms.includes(market.id)) { hidden++; continue; }
      if (it.preferred && it.preferred !== market.id && ms.length > 1) elsewhere.push(it);
      else main.push(it);
    }
    const cats = new Map();
    for (const it of main.sort((a, b) => a.name.localeCompare(b.name, 'pt'))) {
      const c = CATEGORIES.includes(it.category) ? it.category : 'Outros';
      if (!cats.has(c)) cats.set(c, []);
      cats.get(c).push(it);
    }
    const sections = CATEGORIES.filter((c) => cats.has(c)).map((c) => [c, cats.get(c)]);
    const cart = items.filter((i) => i.onList && i.inCart).sort((a, b) => (b.cartAt || 0) - (a.cartAt || 0));
    return { sections, elsewhere, hidden, cart, mainCount: main.length };
  }, [items, market]);

  const displayPrice = useCallback((it) => {
    if (market) {
      const p = priceAt(it, market.id);
      return p ? { ...p, m: null } : null;
    }
    if (it.preferred) {
      const p = priceAt(it, it.preferred);
      if (p) return { ...p, m: it.preferred };
    }
    const b = bestMarket(it);
    return b ? { ...b.p, m: b.m } : null;
  }, [market]);

  const total = useMemo(() => {
    let sum = 0, priced = 0;
    for (const [, list] of groups.sections) for (const it of list) {
      const p = displayPrice(it);
      const n = parseFloat(String(it.qty || '').replace(',', '.'));
      if (p) { sum += p.price * (n > 0 && n < 100 ? n : 1); priced++; }
    }
    return { sum, priced };
  }, [groups, displayPrice]);

  // ---- Actions ----
  const toggleCart = (it) => repo.patchItem(it.id, { inCart: !it.inCart, cartAt: Date.now() });

  const finishShopping = async () => {
    const cart = groups.cart;
    const now = Date.now();
    await repo.patchMany(cart.map((i) => [i.id, { onList: false, inCart: false, lastBought: now }]));
    say(`${cart.length} ${cart.length === 1 ? 'item comprado' : 'itens comprados'}`, () =>
      repo.patchMany(cart.map((i) => [i.id, { onList: true, inCart: true }])),
    );
  };

  const addByName = async (raw, existing) => {
    const name = raw.trim().replace(/\s+/g, ' ');
    if (!name) return;
    const found = existing || items.find((i) => i.nameKey === nameKey(name));
    if (found) {
      if (found.onList && !found.inCart) { say(`${found.name} já está na lista`); return; }
      await repo.patchItem(found.id, { onList: true, inCart: false, addedAt: Date.now() });
      const remembered = Object.values(found.products || {}).some((e) => e.picks?.length || e.term);
      say(remembered ? `${found.name} de volta, com as marcas que escolheste` : `${found.name} de volta à lista`);
      return;
    }
    const id = `i-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`;
    const item = {
      id, name: name.charAt(0).toUpperCase() + name.slice(1), nameKey: nameKey(name), category: 'Outros',
      note: '', qty: '', markets: market ? [market.id] : [], preferred: null, products: {},
      onList: true, inCart: false, addedAt: Date.now(), lastBought: 0,
    };
    await repo.saveItem(item);
    say(`${item.name} adicionado`, undefined);
    setEditing(id);
  };

  if (!snap) return <div className="boot"><span className="boot-mark">Compras</span></div>;

  const editingItem = editing ? byId[editing] : null;
  const pickerItem = picker ? byId[picker.itemId] : null;

  return (
    <div className="app" style={{ '--market': market?.color || 'var(--ink)' }}>
      <header className="top">
        <div className="top-row">
          <span className="eyebrow">Onde estás?</span>
          <button className="icon-btn" aria-label="Definições" onClick={() => setSettings(true)}>
            <Icon name="gear" />
          </button>
        </div>
        <nav className="chips" aria-label="Mercado">
          <button className={`chip ${!market ? 'on' : ''}`} onClick={() => setView('all')}>Todos</button>
          {markets.map((m) => (
            <button key={m.id} className={`chip ${market?.id === m.id ? 'on' : ''}`} style={{ '--c': m.color }}
              onClick={() => setView(m.id)}>
              <span className="chip-dot" />{m.name}
            </button>
          ))}
        </nav>
      </header>

      <section className="sign" aria-live="polite">
        <h1 className="sign-name">{market ? market.name : 'Todos os mercados'}</h1>
        <p className="sign-meta">
          {groups.mainCount === 0 ? 'Nada por comprar aqui' : `${groups.mainCount} por comprar`}
          {total.priced > 0 && <> · cerca de <b>{eur(total.sum)}</b>{total.priced < groups.mainCount && ` (${total.priced} com preço)`}</>}
        </p>
      </section>

      <main className="list">
        {groups.sections.map(([cat, list]) => (
          <section key={cat} className="group">
            <h2 className="group-title">{cat}</h2>
            <ul>
              {list.map((it) => (
                <ItemRow key={it.id} item={it} markets={markets} view={market?.id} price={displayPrice(it)}
                  onToggle={() => toggleCart(it)} onOpen={() => setEditing(it.id)} />
              ))}
            </ul>
          </section>
        ))}

        {groups.elsewhere.length > 0 && (
          <section className="group dim">
            <h2 className="group-title">Também há aqui, mas preferes outro mercado</h2>
            <ul>
              {groups.elsewhere.map((it) => (
                <ItemRow key={it.id} item={it} markets={markets} view={market?.id} price={displayPrice(it)}
                  onToggle={() => toggleCart(it)} onOpen={() => setEditing(it.id)} />
              ))}
            </ul>
          </section>
        )}

        {market && groups.hidden > 0 && (
          <p className="hidden-note">
            {groups.hidden} {groups.hidden === 1 ? 'item só se compra' : 'itens só se compram'} noutros mercados.{' '}
            <button className="link" onClick={() => setView('all')}>Ver todos</button>
          </p>
        )}

        {groups.mainCount === 0 && groups.elsewhere.length === 0 && groups.cart.length === 0 && (
          <div className="empty">
            <p className="empty-title">Lista vazia</p>
            <p>Escreve em baixo o que falta em casa. Os itens que já compraste antes voltam com as marcas e mercados que escolheste.</p>
          </div>
        )}

        {groups.cart.length > 0 && (
          <section className="group cart">
            <div className="cart-head">
              <h2 className="group-title">No carrinho · {groups.cart.length}</h2>
              <button className="btn small" onClick={finishShopping}>Terminar compras</button>
            </div>
            <ul>
              {groups.cart.map((it) => (
                <ItemRow key={it.id} item={it} markets={markets} view={market?.id} price={displayPrice(it)} done
                  onToggle={() => toggleCart(it)} onOpen={() => setEditing(it.id)} />
              ))}
            </ul>
          </section>
        )}
      </main>

      <AddBar items={items} onAdd={addByName} markets={markets} />

      {toast && (
        <div className="toast" role="status">
          <span>{toast.msg}</span>
          {toast.undo && <button className="link" onClick={() => { toast.undo(); setToast(null); }}>Anular</button>}
        </div>
      )}

      {editingItem && (
        <ItemSheet item={editingItem} markets={markets} repo={repo} onClose={() => setEditing(null)}
          onPick={(marketId) => setPicker({ itemId: editingItem.id, marketId })} say={say} />
      )}
      {pickerItem && (
        <ProductPicker item={pickerItem} market={markets.find((m) => m.id === picker.marketId)} repo={repo}
          onClose={() => setPicker(null)} />
      )}
      {settings && (
        <Settings repo={repo} meta={snap.meta} items={items} onClose={() => setSettings(false)} onLeave={onLeave} say={say} />
      )}
    </div>
  );
}

function ItemRow({ item, markets, view, price, done, onToggle, onOpen }) {
  const entry = view ? item.products?.[view] : item.products?.[price?.m || item.preferred];
  const product = price?.product;
  const sub = product ? [product.brand && !product.name.includes(product.brand) ? product.brand : null, product.name !== item.name ? product.name : null, product.size].filter(Boolean).join(' · ')
    : entry?.mode === 'cheapest' ? `O mais barato: ${entry.term}` : '';
  return (
    <li className={`row ${done ? 'done' : ''}`}>
      <button className="check" role="checkbox" aria-checked={!!done} aria-label={`${done ? 'Tirar do carrinho' : 'Pôr no carrinho'}: ${item.name}`} onClick={onToggle}>
        <Icon name="check" />
      </button>
      <button className="row-body" onClick={onOpen}>
        <span className="row-name">
          {item.name}
          {item.qty && <span className="row-qty"> × {item.qty}</span>}
        </span>
        {(sub || item.note) && <span className="row-sub">{sub || item.note}</span>}
        {sub && item.note && <span className="row-note">{item.note}</span>}
        {!view && <MarketBadges item={item} markets={markets} />}
      </button>
      {price && <PriceTag price={price} market={!view && price.m ? markets.find((m) => m.id === price.m) : null} />}
    </li>
  );
}
