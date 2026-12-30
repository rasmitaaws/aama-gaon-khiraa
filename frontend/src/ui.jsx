import { createContext, useCallback, useContext, useEffect, useId, useRef, useState } from 'react';
import { api } from './api.js';

/* ---------- words and numbers ---------- */
export const rs = p => (p < 0 ? '-' : '') + '₹' + (Math.abs(p) / 100).toLocaleString('en-IN', { minimumFractionDigits: p % 100 ? 2 : 0, maximumFractionDigits: 2 });
export const lit = n => (+n).toLocaleString('en-IN', { maximumFractionDigits: 1 }) + ' L';
export const fmt = (d, o) => new Date(d + 'T12:00:00Z').toLocaleDateString('en-IN', { timeZone: 'UTC', ...o });
export const day = d => fmt(d, { weekday: 'short', day: 'numeric', month: 'short' });
export const plus = (d, n) => new Date(Date.parse(d + 'T00:00:00Z') + n * 864e5).toISOString().slice(0, 10);
export const hour = h => (h % 12 || 12) + (h < 12 ? ' am' : ' pm');
export const amount = o => [+o.litres && lit(o.litres), +o.kg && (o.kg < 1 ? Math.round(o.kg * 1000) + ' g' : +(+o.kg).toFixed(2) + ' kg')].filter(Boolean).join(' + ');
export const WEEK = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
export const TYPES = { home: 'Home', shop: 'Shop or hostel', society: 'Housing society' };
export const PATTERNS = { daily: 'Every day', alternate: 'Every other day', days: 'Chosen weekdays' };
export const often = s => s.pattern === 'days' ? s.days.map(d => WEEK[d]).join(', ') : PATTERNS[s.pattern].toLowerCase();
export const rateOf = (c, fat, snf) => Math.max(0, Math.round(c.baseRate + (fat - c.baseFat) * 10 * c.fatStep + (snf - c.baseSnf) * 10 * c.snfStep));
export const priceRule = c => `${rs(c.baseRate)} a litre at ${c.baseFat}% fat and ${c.baseSnf}% SNF. Each 0.1% of fat changes it by ${rs(c.fatStep)}, and each 0.1% of SNF by ${rs(c.snfStep)}.`;
const nice = m => m.replace(/\d{4}-\d\d-\d\d/g, day);

/* ---------- shared by every screen ---------- */
export const App = createContext(null);
export const useApp = () => useContext(App);

/** Loads a screen's data. Older answers never replace newer ones. */
export function useData(action, params) {
  const { toast } = useApp(), [data, setData] = useState(null), turn = useRef(0), key = JSON.stringify(params || {});
  const reload = useCallback(async () => {
    const my = ++turn.current;
    try { const d = await api(action, JSON.parse(key)); if (my === turn.current) setData(d); } catch (e) { if (my === turn.current) toast(e.message, true); }
  }, [action, key, toast]);
  useEffect(() => { reload(); return () => { turn.current++; }; }, [reload]);
  /** Does something, says so, then loads the screen again. Gives back the answer, or null if it failed. */
  const act = async (name, d, ok) => { try { const r = await api(name, d); if (ok) toast(ok); await reload(); return r; } catch (e) { toast(e.message, true); return null; } };
  return [data, act, reload];
}

export function Button({ main, small, className = '', ...p }) { return <button type="button" className={`btn ${main ? 'main' : ''} ${className}`} {...p} />; }
export function Tag({ tone = '', children }) { return <span className={'tag ' + tone}>{children}</span>; }
export function Row({ children }) { return <div className="row">{children}</div>; }

/** Any labelled box: text by default, a list when options are given. */
export function Field({ label, hint, name, options, wide, value, ...p }) {
  const id = useId(), box = options
    ? <select id={id} name={name} defaultValue={value ?? ''} {...p}>{options.map(([v, t]) => <option key={v} value={v}>{t}</option>)}</select>
    : <input id={id} name={name} defaultValue={value ?? ''} {...p} />;
  return <div className={'field' + (wide ? ' wide' : '')}><label htmlFor={id}>{label}{hint && <small>{hint}</small>}</label>{box}</div>;
}
export const Num = p => <Field type="number" step="0.01" min="0" inputMode="decimal" {...p} />;
export function Tick({ label, wide, ...p }) { return <label className={'tick' + (wide ? ' wide' : '')}><input type="checkbox" {...p} />{label}</label>; }

/** A form that sends its fields to the backend and shows any problem next to the button. */
export function Form({ action, button, ok, extra, done, cancel, plain, main = true, children, onInput }) {
  const { toast } = useApp(), [error, setError] = useState(''), [busy, setBusy] = useState(false);
  const send = async ev => {
    ev.preventDefault(); const f = ev.currentTarget, fd = new FormData(f), data = { ...Object.fromEntries(fd), ...extra };
    if (fd.has('days')) data.days = fd.getAll('days');
    setBusy(true); setError('');
    try { const r = await api(action, data); if (ok) toast(ok); f.reset(); await done?.(r, data); } catch (e) { setError(nice(e.message)); }
    setBusy(false);
  };
  return <form className={plain ? 'fields' : 'fields panel'} onSubmit={send} onInput={onInput}>{children}
    {error && <p className="error wide" role="alert">{error}</p>}
    <div className="acts wide"><Button type="submit" main={main} disabled={busy}>{busy ? 'Saving…' : button}</Button>{cancel && <Button onClick={cancel}>Cancel</Button>}</div></form>;
}

/** The blue title band, the same on every page. */
export function Page({ title, note, side, children }) {
  return <><div className="band"><div className="wrap"><div><h1>{title}</h1>{note && <p>{note}</p>}</div>{side}</div></div><div className="wrap body">{children}</div></>;
}
export const Loading = () => <Page title="One moment"><p>Loading…</p></Page>;
export function Section({ id, title, note, children }) { return <section id={id}>{title && <h2>{title}</h2>}{note && <p>{note}</p>}{children}</section>; }
export function Facts({ items }) { return <div className="facts">{items.map(([n, t]) => <div key={t}><b>{n}</b><span>{t}</span></div>)}</div>; }
export function Table({ heads, rows, empty, max = 100 }) {
  if (!rows.length) return <p>{empty}</p>;
  return <><table><thead><tr>{heads.map(h => <th key={h}>{h}</th>)}</tr></thead><tbody>{rows.slice(0, max).map(([key, ...cells]) => <tr key={key}>{cells.map((c, i) => <td key={i} data-l={heads[i]}>{c}</td>)}</tr>)}</tbody></table>
    {rows.length > max && <p className="hint">Showing {max} of {rows.length}. Search to find the rest.</p>}</>;
}
export function PasswordForm() {
  return <Section title="Change password"><Form action="changePassword" button="Change password" ok="Password changed" main={false}>
    <Field label="Current password" name="old" type="password" required autoComplete="current-password" /><Field label="New password" name="password" type="password" minLength="8" required autoComplete="new-password" /></Form></Section>;
}
export const useNice = () => nice;
