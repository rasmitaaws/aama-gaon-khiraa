import { Component, useCallback, useEffect, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { DEMO, IN_APP, api, resetDemo, viewAs } from './api.js';
import { Bills, Collection, Customers, Deliveries, Farmers, Setup, Wallets } from './Admin.jsx';
import Customer from './Customer.jsx';
import Farmer from './Farmer.jsx';
import { Home, Join, SignIn } from './Home.jsx';
import { Poster, Start } from './Start.jsx';
import { App, Button, useNice } from './ui.jsx';
import './style.css';

const START = { admin: 'admin-deliveries', customer: 'my-milk', farmer: 'my-supply', staff: 'admin-collection' };
const APP_ONLY = ['customer', 'farmer'];
const SCREENS = {
  home: { show: Home }, start: { show: Start, out: true }, join: { show: Join, out: true }, 'sign-in': { show: SignIn, out: true },
  'my-milk': { show: Customer, role: 'customer' }, 'my-supply': { show: Farmer, role: 'farmer' },
  'admin-deliveries': { show: Deliveries, role: 'admin', tab: 'Deliveries' }, 'admin-customers': { show: Customers, role: 'admin', tab: 'Customers' }, 'admin-wallets': { show: Wallets, role: 'admin', tab: 'Wallets' },
  'admin-collection': { show: Collection, role: 'admin', staff: true, tab: 'Milk collection' }, 'admin-farmers': { show: Farmers, role: 'admin', tab: 'Farmers' }, 'admin-bills': { show: Bills, role: 'admin', tab: 'Farmer bills' }, 'admin-poster': { show: Poster, role: 'admin', tab: 'QR poster' }, 'admin-setup': { show: Setup, role: 'admin', tab: 'Setup' }
};
/* The browser may offer installation before React is ready, so listen from the first moment. */
let offered = null;
addEventListener('beforeinstallprompt', e => { e.preventDefault(); offered = e; dispatchEvent(new Event('can-install')); });
const fromHash = () => SCREENS[location.hash.slice(1)] ? location.hash.slice(1) : 'home';

/** If a screen breaks, people see a way out instead of an empty page. */
class Safe extends Component {
  state = { broken: false };
  static getDerivedStateFromError() { return { broken: true }; }
  render() { return this.state.broken ? <div className="wait"><h2>This page stopped working</h2><p>Your saved records are safe.</p><br /><Button main onClick={() => location.reload()}>Open it again</Button></div> : this.props.children; }
}

function Question({ q, close }) {
  const box = useRef(); useEffect(() => { box.current.showModal(); }, []);
  return <dialog ref={box} onCancel={e => { e.preventDefault(); close(false); }}><form onSubmit={e => { e.preventDefault(); close(q.number ? new FormData(e.currentTarget).get('n') : true); }}><h3>{q.title}</h3><p>{q.text}</p>{q.number && <input name="n" aria-label={q.title} type="number" step="0.1" min="0" max={q.number.max} defaultValue={q.number.value} required />}<div className="acts"><Button main type="submit" autoFocus={!q.number}>{q.yes}</Button>{q.yes !== 'Done' && <Button onClick={() => close(false)}>Go back</Button>}</div></form></dialog>;
}

function Site() {
  const [home, setHome] = useState(null), [view, setView] = useState(fromHash), [message, setMessage] = useState(null), [question, setQuestion] = useState(null), [wish, setWish] = useState(null), [prompt, setPrompt] = useState(offered), [round, setRound] = useState(0), [asleep, setAsleep] = useState(false), timer = useRef(), nice = useNice();
  const toast = useCallback((text, bad) => { clearTimeout(timer.current); setMessage({ text: nice(text), bad }); timer.current = setTimeout(() => setMessage(null), bad ? 9000 : 4500); }, [nice]);
  const refresh = useCallback(async () => { try { setHome(await api('home')); setAsleep(false); } catch (e) { toast(e.message, true); } }, [toast]);
  const go = useCallback(v => { location.hash = v; }, []);
  const ask = useCallback((title, text, yes, number) => new Promise(resolve => setQuestion({ title, text, yes, number, resolve })), []);
  useEffect(() => {
    const move = () => { setView(fromHash()); scrollTo(0, 0); refresh(); }, offer = () => setPrompt(offered), wake = () => setAsleep(true);
    addEventListener('hashchange', move); addEventListener('can-install', offer); addEventListener('waking', wake); refresh();
    if (!DEMO && 'serviceWorker' in navigator) navigator.serviceWorker.register('/sw.js').catch(() => {});
    return () => { removeEventListener('hashchange', move); removeEventListener('can-install', offer); removeEventListener('waking', wake); };
  }, [refresh]);
  const user = home?.user, screen = SCREENS[view], allowed = x => x.role === user?.role || (x.staff && user?.role === 'staff'), shut = !IN_APP && (view === 'join' || APP_ONLY.includes(user?.role)),
    wrong = home && !shut && ((screen.role && !allowed(screen)) || (screen.out && user));
  useEffect(() => { if (wrong) go(user ? START[user.role] : 'sign-in'); }, [wrong, user, go]);
  const install = prompt && (() => { prompt.prompt(); offered = null; setPrompt(null); }), Show = shut ? Start : screen.show;
  const demoGo = async role => { if (role) viewAs(role); else { resetDemo(); toast('Demo data reset'); } setWish(null); await refresh(); if (!role) setRound(r => r + 1); go(role ? START[role] : 'home'); };
  useEffect(() => { document.querySelector('.tabs [aria-current]')?.scrollIntoView({ block: 'nearest', inline: 'center' }); }, [view, user]);
  return <App.Provider value={{ home, toast, refresh, go, ask, wish, setWish, install }}>
    {DEMO && <div className="demo"><div className="wrap"><p>Demo with made-up records. View it as</p>{[['customer', 'Customer app'], ['farmer', 'Farmer app'], ['staff', 'Collection centre'], ['admin', 'Admin'], ['', 'Reset']].map(([r, t]) => <button key={t} data-as={r} onClick={() => demoGo(r)}>{t}</button>)}</div></div>}
    {home?.settings.pilot && <div className="note"><div className="wrap">Testing only. No milk will be delivered. Do not send real money.</div></div>}
    <header><div className="wrap"><a className="brand" href="#home"><img src="logo.png" width="66" height="52" alt="" /><span>Sree Jagannath Fresh Milk<small>Village milk and paneer</small></span></a>{home && <nav aria-label="Account">{user
      ? <>{!shut && <a className="btn main" href={'#' + START[user.role]}>{{ admin: 'Dairy admin', staff: 'Milk collection', customer: 'My milk', farmer: 'My supply' }[user.role]}</a>}<Button onClick={async () => { try { go('home'); await api('logout'); await refresh(); } catch (e) { toast(e.message, true); } }}>Sign out</Button></>
      : IN_APP ? <><a className="btn" href="#sign-in">Sign in</a><a className="btn main" href="#join">Open an account</a></> : <><a className="btn" href="#sign-in">Staff sign in</a><a className="btn main" href="#start">Get the app</a></>}</nav>}</div>
      {user?.role === 'admin' && screen.role === 'admin' && <nav className="tabs" aria-label="Dairy admin"><div className="wrap">{Object.entries(SCREENS).filter(([, x]) => x.tab).map(([k, x]) => <a key={k} href={'#' + k} aria-current={k === view ? 'page' : undefined}>{x.tab}</a>)}</div></nav>}</header>
    <main>{home && !wrong ? <Safe key={view + round}><Show /></Safe> : <p className="wait">{asleep ? 'Waking up the dairy. This can take a minute or two the first time.' : 'Opening the dairy…'}</p>}</main>
    {home && <footer><div className="wrap"><div><h3>Sree Jagannath Fresh Milk</h3><p>Gop Block, Puri District, Odisha</p></div>{home.settings.phone && <div><h3>Call us</h3><p><a href={'tel:+91' + home.settings.phone}>+91 {home.settings.phone}</a></p></div>}{home.settings.fssai && <div><h3>FSSAI</h3><p>{home.settings.fssai}</p></div>}</div></footer>}
    <div id="toast" role="status" aria-live="polite" className={message?.bad ? 'bad' : ''}>{message?.text}</div>
    {question && <Question key={question.title} q={question} close={a => { setQuestion(null); question.resolve(a); }} />}
  </App.Provider>;
}
createRoot(document.getElementById('root')).render(<Site />);
