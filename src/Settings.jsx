import React, { useState } from 'react';
import { cloud, formatCode, leaveList } from './data.js';
import { Sheet } from './ui.jsx';

const PALETTE = ['#E3262F', '#2E9E44', '#0F7A5A', '#1F5FD1', '#E07A10', '#6B4BA8', '#B8327A', '#3A4A5C'];

export default function Settings({ repo, meta, items, onClose, onLeave, say }) {
  const [newMarket, setNewMarket] = useState('');
  const markets = meta.markets || [];

  const copy = async () => {
    try { await navigator.clipboard.writeText(formatCode(repo.listId)); say('Código copiado'); }
    catch { say('Não foi possível copiar. Escreve o código à mão.'); }
  };

  const addMarket = (e) => {
    e.preventDefault();
    const name = newMarket.trim();
    if (!name) return;
    const id = name.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().replace(/[^a-z0-9]+/g, '') + '-' + Date.now().toString(36).slice(-3);
    const short = name.replace(/[^A-Za-zÀ-ú ]/g, '').split(' ').filter(Boolean).map((w) => w[0]).join('').slice(0, 3).toUpperCase() || name.slice(0, 3).toUpperCase();
    repo.saveMeta({ markets: [...markets, { id, name, short: short.length < 2 ? name.slice(0, 3).toUpperCase() : short, color: PALETTE[markets.length % PALETTE.length], online: false }] });
    setNewMarket('');
  };

  const removeMarket = (m) => {
    const used = items.filter((i) => i.markets?.includes(m.id)).length;
    if (used && !confirm(`${used} itens usam o ${m.name}. Remover mesmo assim?`)) return;
    repo.saveMeta({ markets: markets.filter((x) => x.id !== m.id) });
  };

  return (
    <Sheet title="Definições" onClose={onClose}>
      <h3 className="section-label">Partilhar</h3>
      {cloud ? (
        <>
          <p className="hint">Noutro telemóvel, abre a app e escolhe “Entrar com código”.</p>
          <div className="code-box">
            <span className="code">{formatCode(repo.listId)}</span>
            <button className="btn small" onClick={copy}>Copiar</button>
          </div>
          <button className="link" onClick={() => {
            if (confirm('Sair desta lista neste telemóvel? A lista continua guardada para os outros.')) { leaveList(); onLeave(); }
          }}>Usar outra lista neste telemóvel</button>
        </>
      ) : (
        <p className="hint">Esta lista está guardada só neste aparelho. Liga o Firebase (ver SETUP.md) para a partilhar entre telemóveis.</p>
      )}

      <h3 className="section-label">Mercados</h3>
      <ul className="mkt-admin">
        {markets.map((m) => (
          <li key={m.id} style={{ '--c': m.color }}>
            <span className="chip-dot" />
            <span className="grow">{m.name}{m.online && <span className="muted"> · preços automáticos</span>}</span>
            <button className="link danger" onClick={() => removeMarket(m)}>Remover</button>
          </li>
        ))}
      </ul>
      <form className="searchrow" onSubmit={addMarket}>
        <label className="field grow">
          <span className="sr">Novo mercado</span>
          <input value={newMarket} onChange={(e) => setNewMarket(e.target.value)} placeholder="Novo mercado (ex.: Minipreço)" />
        </label>
        <button className="btn small" type="submit" disabled={!newMarket.trim()}>Adicionar</button>
      </form>
      <p className="hint">Preços automáticos: Continente, Pingo Doce e Auchan. Nos outros, escreve o preço no item.</p>
    </Sheet>
  );
}
