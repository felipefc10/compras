import React, { useState } from 'react';
import { createList, joinList, parseCode } from './data.js';

export default function Onboarding({ onReady }) {
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState(null);
  const [error, setError] = useState(null);

  const create = async () => {
    setBusy('create'); setError(null);
    try { onReady(await createList()); }
    catch (e) { setError(`Não foi possível criar a lista: ${e.message}`); setBusy(null); }
  };
  const join = async (e) => {
    e.preventDefault();
    setBusy('join'); setError(null);
    try { onReady(await joinList(code)); }
    catch (err) { setError(err.message.startsWith('Não') ? err.message : `Não foi possível entrar: ${err.message}`); setBusy(null); }
  };

  return (
    <div className="onboard">
      <h1 className="sign-name">Compras</h1>
      <p className="onboard-lead">Uma lista partilhada entre os vossos telemóveis, com os mercados e preços de cada item.</p>

      <section className="onboard-card">
        <h2 className="section-label">Primeiro telemóvel</h2>
        <p className="hint">Cria a lista. Já vem com os itens da nota do Keep.</p>
        <button className="btn wide" onClick={create} disabled={!!busy}>{busy === 'create' ? 'A criar…' : 'Criar lista'}</button>
      </section>

      <section className="onboard-card">
        <h2 className="section-label">Já existe uma lista</h2>
        <p className="hint">No outro telemóvel, abre Definições para ver o código.</p>
        <form onSubmit={join} className="searchrow">
          <label className="field grow">
            <span className="sr">Código da lista</span>
            <input value={code} onChange={(e) => setCode(e.target.value)} placeholder="XXXX-XXXX-XXXX" autoCapitalize="characters" autoComplete="off" />
          </label>
          <button className="btn small" type="submit" disabled={!!busy || parseCode(code).length !== 12}>{busy === 'join' ? 'A entrar…' : 'Entrar'}</button>
        </form>
      </section>
      {error && <p className="error">{error}</p>}
    </div>
  );
}
