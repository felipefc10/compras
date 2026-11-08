import React, { useEffect, useMemo, useRef, useState } from 'react';
import { searchStore } from './api.js';
import { cheapestOf, matchesFilter, eur } from './prices.js';
import { Sheet, Icon } from './ui.jsx';

export default function ProductPicker({ item, market, repo, onClose }) {
  const entry = item.products?.[market.id] || {};
  const [mode, setMode] = useState(entry.mode || 'pick');
  const [q, setQ] = useState(entry.term || item.name);
  const [filter, setFilter] = useState(entry.filter || '');
  const [results, setResults] = useState(null);
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(false);
  const [picked, setPicked] = useState(() => Object.fromEntries((entry.picks || []).map((p) => [p.id, p])));
  const seq = useRef(0);

  const run = async (term) => {
    if (!term.trim()) return;
    const n = ++seq.current;
    setLoading(true); setError(null);
    try {
      const r = await searchStore(market.id, term.trim());
      if (n === seq.current) setResults(r);
    } catch (e) {
      if (n === seq.current) setError(`Não foi possível pesquisar no ${market.name}. Verifica a ligação e tenta outra vez.`);
    } finally {
      if (n === seq.current) setLoading(false);
    }
  };
  useEffect(() => { run(q); }, []); // eslint-disable-line react-hooks/exhaustive-deps

  const best = useMemo(() => (mode === 'cheapest' && results ? cheapestOf(results, filter) : null), [mode, results, filter]);
  const shown = useMemo(() => {
    if (!results) return [];
    if (mode !== 'cheapest') return results;
    const score = (p) => (p.unitPrice != null ? p.unitPrice : p.price);
    return results.filter((p) => matchesFilter(p, filter)).sort((a, b) => score(a) - score(b));
  }, [results, mode, filter]);

  const toggle = (p) => setPicked((cur) => {
    const next = { ...cur };
    if (next[p.id]) delete next[p.id]; else next[p.id] = p;
    return next;
  });

  const save = async () => {
    const base = { manual: entry.manual ?? null, checkedAt: Date.now() };
    const value = mode === 'cheapest'
      ? { ...base, mode, term: q.trim(), filter: filter.trim(), best, picks: [] }
      : {
          ...base, mode, term: '', filter: '',
          picks: Object.values(picked).map((p) => ({ ...p, qty: p.qty ?? (p.price && p.unitPrice ? p.price / p.unitPrice : null) })),
        };
    const markets = item.markets?.includes(market.id) ? item.markets : [...(item.markets || []), market.id];
    await repo.patchItem(item.id, { products: { ...item.products, [market.id]: value }, markets });
    onClose();
  };

  const count = Object.keys(picked).length;
  const canSave = mode === 'cheapest' ? !!q.trim() : count > 0;

  return (
    <Sheet tall title={`${item.name} no ${market.name}`} onClose={onClose}
      footer={<button className="btn wide" disabled={!canSave} onClick={save}>
        {mode === 'cheapest' ? 'Usar o mais barato' : count > 1 ? `Guardar ${count} produtos` : 'Guardar produto'}
      </button>}>
      <div className="seg" role="tablist" aria-label="Como escolher">
        <button role="tab" aria-selected={mode === 'pick'} className={mode === 'pick' ? 'on' : ''} onClick={() => setMode('pick')}>Marca certa</button>
        <button role="tab" aria-selected={mode === 'cheapest'} className={mode === 'cheapest' ? 'on' : ''} onClick={() => setMode('cheapest')}>O mais barato</button>
      </div>
      <p className="hint">
        {mode === 'pick'
          ? 'Escolhe o produto que compras. Podes escolher mais do que um: mostra-se o mais barato do dia.'
          : 'Todos os dias procura este termo e escolhe o mais barato por kg ou litro.'}
      </p>
      <form className="searchrow" onSubmit={(e) => { e.preventDefault(); run(q); }}>
        <label className="field grow">
          <span className="sr">Pesquisar no {market.name}</span>
          <input value={q} onChange={(e) => setQ(e.target.value)} placeholder={`Pesquisar no ${market.name}`} enterKeyHint="search" />
        </label>
        <button className="btn small" type="submit"><Icon name="search" />Pesquisar</button>
      </form>
      {mode === 'cheapest' && (
        <label className="field">
          <span className="label">Só produtos com estas palavras</span>
          <input value={filter} onChange={(e) => setFilter(e.target.value)} placeholder="Ex.: meio gordo 1l  (usa -chocolate para excluir)" />
        </label>
      )}

      {loading && <p className="hint">A pesquisar…</p>}
      {error && <p className="error">{error}</p>}
      {results && !loading && results.length === 0 && <p className="hint">Nada encontrado para “{q}”. Tenta outra palavra.</p>}
      {results && !loading && results.length > 0 && shown.length === 0 && <p className="hint">Nenhum resultado tem as palavras “{filter}”.</p>}

      <ul className="results">
        {shown.map((p) => {
          const sel = mode === 'pick' ? !!picked[p.id] : best?.id === p.id;
          return (
            <li key={p.id}>
              <button className={`result ${sel ? 'sel' : ''}`} onClick={() => mode === 'pick' && toggle(p)}
                aria-pressed={mode === 'pick' ? sel : undefined} disabled={mode !== 'pick'}>
                {p.image ? <img src={p.image} alt="" className="result-img" loading="lazy" /> : <span className="result-img" />}
                <span className="result-text">
                  <span className="result-name">{p.name}</span>
                  <span className="result-sub">{[p.size, p.unitPrice != null && `${eur(p.unitPrice)}/${p.unit}`].filter(Boolean).join(' · ')}</span>
                  {mode === 'cheapest' && sel && <span className="result-best">Mais barato agora</span>}
                </span>
                <span className="result-price">
                  {p.promo && <span className="tag-flag">Promo</span>}
                  {eur(p.price)}
                </span>
                {mode === 'pick' && <span className="result-check"><Icon name="check" /></span>}
              </button>
            </li>
          );
        })}
      </ul>
    </Sheet>
  );
}
