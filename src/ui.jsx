import React, { useEffect, useRef } from 'react';

export function PriceTag({ price, market, size = 'md' }) {
  const [int, dec] = price.price.toFixed(2).split('.');
  return (
    <span className={`tag ${size} ${price.promo ? 'promo' : ''} ${price.manual ? 'manual' : ''}`}
      title={price.manual ? 'Preço escrito à mão' : undefined}>
      {market && <span className="tag-market" style={{ '--c': market.color }}>{market.short}</span>}
      {price.promo && <span className="tag-flag">Promo</span>}
      <span className="tag-price">
        <span className="tag-int">{int}</span>
        <span className="tag-dec">,{dec}</span>
        <span className="tag-cur">€</span>
      </span>
      {price.unitPrice != null && price.unit && (
        <span className="tag-unit">{price.unitPrice.toFixed(2).replace('.', ',')} €/{price.unit}</span>
      )}
    </span>
  );
}

export function MarketBadges({ item, markets }) {
  const ms = item.markets || [];
  if (!ms.length) return null;
  return (
    <span className="badges">
      {ms.map((id) => {
        const m = markets.find((x) => x.id === id);
        if (!m) return null;
        const pref = item.preferred === id && ms.length > 1;
        return (
          <span key={id} className={`badge ${pref ? 'pref' : ''}`} style={{ '--c': m.color }} title={pref ? `${m.name} (preferido)` : m.name}>
            {m.short}
          </span>
        );
      })}
    </span>
  );
}

// Saves `value` shortly after the user stops typing, and once more when the component
// unmounts (sheet closed with ✕ / Back), so nothing typed is ever lost.
export function useAutosave(value, save, delay = 500) {
  const saved = useRef(value);
  const latest = useRef({ value, save });
  latest.current = { value, save };
  useEffect(() => {
    if (value === saved.current) return;
    const t = setTimeout(() => { saved.current = value; save(value); }, delay);
    return () => clearTimeout(t);
  }, [value]); // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => () => {
    const { value: v, save: s } = latest.current;
    if (v !== saved.current) { saved.current = v; s(v); }
  }, []);
}

export function Sheet({ title, onClose, children, footer, tall, label }) {
  const ref = useRef(null);
  const close = useRef(onClose);
  close.current = onClose;
  useEffect(() => {
    const prev = document.activeElement;
    const onKey = (e) => e.key === 'Escape' && close.current();
    document.addEventListener('keydown', onKey);
    ref.current?.focus({ preventScroll: true });
    return () => { document.removeEventListener('keydown', onKey); prev?.focus?.({ preventScroll: true }); };
  }, []);
  return (
    <div className="scrim" onClick={(e) => e.target === e.currentTarget && onClose()}>
      <div className={`sheet ${tall ? 'tall' : ''}`} role="dialog" aria-modal="true" aria-label={label || title} tabIndex={-1} ref={ref}>
        <div className="sheet-head">
          <h2 className="sheet-title">{title}</h2>
          <button className="icon-btn" aria-label="Fechar" onClick={onClose}><Icon name="close" /></button>
        </div>
        <div className="sheet-body">{children}</div>
        {footer && <div className="sheet-foot">{footer}</div>}
      </div>
    </div>
  );
}

const PATHS = {
  check: <path d="M5 12.5l4.2 4.2L19 7" />,
  close: <path d="M6 6l12 12M18 6L6 18" />,
  gear: (
    <>
      <circle cx="12" cy="12" r="3.2" />
      <path d="M12 2.8v2.4M12 18.8v2.4M21.2 12h-2.4M5.2 12H2.8M18.5 5.5l-1.7 1.7M7.2 16.8l-1.7 1.7M18.5 18.5l-1.7-1.7M7.2 7.2L5.5 5.5" />
    </>
  ),
  star: <path d="M12 3.5l2.6 5.4 5.9.8-4.3 4.1 1 5.8L12 16.8l-5.2 2.8 1-5.8-4.3-4.1 5.9-.8z" />,
  search: <><circle cx="11" cy="11" r="6.5" /><path d="M16 16l4.5 4.5" /></>,
  plus: <path d="M12 5v14M5 12h14" />,
  ext: <path d="M14 5h5v5M19 5l-8 8M11 6H6v12h12v-5" />,
  sync: <path d="M4 12a8 8 0 0 1 13.7-5.6L20 9M20 4v5h-5M20 12a8 8 0 0 1-13.7 5.6L4 15M4 20v-5h5" />,
};

export function Icon({ name, filled }) {
  return (
    <svg className="icon" viewBox="0 0 24 24" aria-hidden="true" fill={filled ? 'currentColor' : 'none'}
      stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
      {PATHS[name]}
    </svg>
  );
}
