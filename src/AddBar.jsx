import React, { useMemo, useState } from 'react';
import { nameKey } from './seed.js';
import { Icon } from './ui.jsx';

export default function AddBar({ items, onAdd, markets }) {
  const [text, setText] = useState('');
  const [focus, setFocus] = useState(false);

  const suggestions = useMemo(() => {
    const k = nameKey(text);
    if (!k) return [];
    const words = k.split(' ');
    return items
      .filter((i) => !(i.onList && !i.inCart) && words.every((w) => i.nameKey.includes(w)))
      .sort((a, b) => (b.nameKey.startsWith(k) - a.nameKey.startsWith(k)) || (b.lastBought || 0) - (a.lastBought || 0))
      .slice(0, 6);
  }, [text, items]);

  const submit = (e) => {
    e.preventDefault();
    if (!text.trim()) return;
    onAdd(text);
    setText('');
  };

  const remembered = (it) => {
    const parts = [];
    for (const [m, e] of Object.entries(it.products || {})) {
      const mk = markets.find((x) => x.id === m);
      const p = e.picks?.[0];
      const tag = mk ? ` (${mk.short})` : '';
      if (e.mode === 'cheapest') parts.push(`o mais barato${tag}`);
      else if (p) parts.push(`${p.brand || p.name}${tag}`);
    }
    return parts.slice(0, 2).join(', ');
  };

  return (
    <form className="addbar" onSubmit={submit}>
      {focus && suggestions.length > 0 && (
        <ul className="suggest" role="listbox" aria-label="Itens que já compraste">
          {suggestions.map((s) => (
            <li key={s.id}>
              <button type="button" role="option" aria-selected="false"
                onPointerDown={(e) => e.preventDefault()}
                onClick={() => { onAdd(s.name, s); setText(''); }}>
                <span className="suggest-name">{s.name}</span>
                <span className="suggest-sub">{remembered(s) || s.category}</span>
              </button>
            </li>
          ))}
        </ul>
      )}
      <label className="addbar-field">
        <span className="sr">Adicionar item</span>
        <input value={text} onChange={(e) => setText(e.target.value)} onFocus={() => setFocus(true)}
          onBlur={() => setTimeout(() => setFocus(false), 120)} placeholder="Adicionar item…"
          enterKeyHint="done" autoCapitalize="sentences" autoComplete="off" />
      </label>
      <button className="add-btn" type="submit" aria-label="Adicionar" disabled={!text.trim()}><Icon name="plus" /></button>
    </form>
  );
}
