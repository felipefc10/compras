import React, { useRef, useState } from 'react';
import { CATEGORIES, nameKey } from './seed.js';
import { priceAt, eur } from './prices.js';
import { Sheet, Icon, PriceTag, useAutosave } from './ui.jsx';

export default function ItemSheet({ item, markets, repo, onClose, onPick, say }) {
  const [name, setName] = useState(item.name);
  const [qty, setQty] = useState(item.qty || '');
  const [note, setNote] = useState(item.note || '');
  const cur = useRef(item);
  cur.current = item;
  const removed = useRef(false);
  const patch = (p) => !removed.current && repo.patchItem(item.id, p);

  useAutosave(name, (v) => {
    const n = v.trim();
    if (n && n !== cur.current.name) patch({ name: n, nameKey: nameKey(n) });
  });
  useAutosave(qty, (v) => patch({ qty: v.trim() }));
  useAutosave(note, (v) => patch({ note: v.trim() }));

  const ms = item.markets || [];
  const toggleMarket = (id) => {
    const next = ms.includes(id) ? ms.filter((x) => x !== id) : [...ms, id];
    const preferred = next.includes(item.preferred) ? item.preferred : null;
    patch({ markets: next, preferred });
  };
  const setPreferred = (id) => patch({ preferred: item.preferred === id ? null : id });
  const setManual = (id, v) => {
    const it = cur.current;
    const val = String(v).trim() === '' ? null : parseFloat(String(v).replace(',', '.'));
    const entry = it.products?.[id] || { mode: 'pick', picks: [] };
    patch({ products: { ...it.products, [id]: { ...entry, manual: Number.isFinite(val) ? val : null } } });
  };
  const clearProduct = (id) => {
    const next = { ...item.products };
    delete next[id];
    patch({ products: next });
  };

  const remove = async () => {
    const copy = { ...item };
    removed.current = true;
    await repo.deleteItem(item.id);
    onClose();
    say(`${item.name} esquecido`, () => repo.saveItem(copy));
  };

  return (
    <Sheet title={item.name} label={`Editar ${item.name}`} onClose={onClose}
      footer={
        <>
          {item.onList
            ? <button className="btn ghost" onClick={() => { patch({ onList: false, inCart: false }); onClose(); }}>Tirar da lista</button>
            : <button className="btn" onClick={() => { patch({ onList: true, inCart: false, addedAt: Date.now() }); onClose(); }}>Pôr na lista</button>}
          <button className="btn danger ghost" onClick={remove}>Esquecer item</button>
        </>
      }>
      <div className="field-row">
        <label className="field grow">
          <span className="label">Nome</span>
          <input value={name} onChange={(e) => setName(e.target.value)} onBlur={() => !name.trim() && setName(item.name)} />
        </label>
        <label className="field qty">
          <span className="label">Quant.</span>
          <input value={qty} onChange={(e) => setQty(e.target.value)} placeholder="1" />
        </label>
      </div>
      <label className="field">
        <span className="label">Categoria</span>
        <select value={item.category} onChange={(e) => patch({ category: e.target.value })}>
          {CATEGORIES.map((c) => <option key={c}>{c}</option>)}
        </select>
      </label>
      <label className="field">
        <span className="label">Nota</span>
        <input value={note} onChange={(e) => setNote(e.target.value)} placeholder="Ex.: só se estiver em promoção" />
      </label>

      <h3 className="section-label">Onde se compra</h3>
      <p className="hint">
        {ms.length === 0 ? 'Sem mercado escolhido: aparece em todos.' : ms.length > 1 ? 'Toca na estrela para escolher o preferido.' : 'Só aparece neste mercado.'}
      </p>
      <ul className="markets">
        {markets.map((m) => {
          const on = ms.includes(m.id);
          const e = item.products?.[m.id];
          const p = priceAt(item, m.id);
          const picks = e?.mode === 'cheapest' ? [] : e?.picks || [];
          return (
            <li key={m.id} className={`mkt ${on ? 'on' : ''}`} style={{ '--c': m.color }}>
              <div className="mkt-head">
                <button className="mkt-toggle" role="switch" aria-checked={on} onClick={() => toggleMarket(m.id)}>
                  <span className="mkt-box"><Icon name="check" /></span>
                  <span className="mkt-name">{m.name}</span>
                </button>
                {on && ms.length > 1 && (
                  <button className={`star ${item.preferred === m.id ? 'on' : ''}`} aria-pressed={item.preferred === m.id}
                    aria-label={`Preferir ${m.name}`} onClick={() => setPreferred(m.id)}>
                    <Icon name="star" filled={item.preferred === m.id} />
                  </button>
                )}
                {p && <PriceTag price={p} size="sm" />}
              </div>
              {on && (
                <div className="mkt-body">
                  {e?.mode === 'cheapest' && (
                    <p className="mkt-line">O mais barato por kg/L para “{e.term}”{e.filter ? ` (${e.filter})` : ''}
                      {e.best && <span className="muted"> — agora: {e.best.name}</span>}</p>
                  )}
                  {picks.map((pk) => (
                    <p key={pk.id} className="mkt-line">
                      {pk.image && <img src={pk.image} alt="" className="thumb" loading="lazy" />}
                      <span>{pk.name}{pk.size && <span className="muted"> · {pk.size}</span>}
                        <span className="muted"> · {eur(pk.price)}</span>{pk.available === false && <span className="warn"> · esgotado</span>}</span>
                    </p>
                  ))}
                  <div className="mkt-actions">
                    {m.online && (
                      <button className="btn small" onClick={() => onPick(m.id)}>
                        <Icon name="search" />{picks.length || e?.mode === 'cheapest' ? 'Mudar produto' : 'Escolher produto'}
                      </button>
                    )}
                    {(!picks.length && e?.mode !== 'cheapest') && (
                      <ManualPrice market={m} initial={e?.manual} onSave={(v) => setManual(m.id, v)} />
                    )}
                    {(picks.length > 0 || e?.mode === 'cheapest') && (
                      <button className="link" onClick={() => clearProduct(m.id)}>Esquecer produto</button>
                    )}
                  </div>
                  {e?.checkedAt && <p className="stamp">Preço verificado {ago(e.checkedAt)}</p>}
                </div>
              )}
            </li>
          );
        })}
      </ul>
    </Sheet>
  );
}

function ManualPrice({ market, initial, onSave }) {
  const [v, setV] = useState(initial != null ? String(initial).replace('.', ',') : '');
  useAutosave(v, onSave);
  return (
    <label className="manual">
      <span className="sr">Preço em {market.name}</span>
      <input inputMode="decimal" placeholder="Preço €" value={v} onChange={(e) => setV(e.target.value.replace(/[^0-9.,]/g, ''))} />
    </label>
  );
}

function ago(t) {
  const min = Math.round((Date.now() - t) / 60000);
  if (min < 2) return 'agora mesmo';
  if (min < 60) return `há ${min} min`;
  const h = Math.round(min / 60);
  if (h < 24) return `há ${h} h`;
  return `há ${Math.round(h / 24)} dias`;
}
