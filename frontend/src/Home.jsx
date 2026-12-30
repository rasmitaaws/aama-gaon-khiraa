import { useState } from 'react';
import { DEMO, IN_APP, viewAs } from './api.js';
import Scene from './Scene.jsx';
import { Button, Field, Form, Row, TYPES, hour, rs, useApp } from './ui.jsx';

const FREQ = { daily: ['Every day', 30, '30 deliveries in 30 days'], alternate: ['Every other day', 15, '15 deliveries in 30 days'], days: ['Weekends', 8, '8 deliveries over 4 weekends'] };

function Planner() {
  const { home, setWish, go, toast } = useApp(), list = home.products;
  const [id, setId] = useState((list[1] || list[0])?.id), [qty, setQty] = useState(1), [pattern, setPattern] = useState('daily');
  const p = list.find(x => x.id === id) || list[0], [, n, words] = FREQ[pattern];
  if (!p) return <div className="card"><h3>Nothing is on sale yet</h3><p>Check back soon.</p></div>;
  const start = () => {
    if (home.user && home.user.role !== 'customer') return toast('Sign out first, then order from a customer account.', true);
    setWish({ productId: p.id, qty, pattern, days: pattern === 'days' ? [0, 6] : [] }); go(!IN_APP ? 'start' : home.user ? 'my-milk' : 'join');
  };
  return <div className="card planner">
    <fieldset><legend>What would you like?</legend><div className="pick two">{list.map(x => <Button key={x.id} aria-pressed={x === p} onClick={() => setId(x.id)}><span>{x.name.replace(/ (g|kg|ml|litres?)$/, '\u00a0$1')}<br />{rs(x.price)}</span></Button>)}</div></fieldset>
    <fieldset><legend>Packs each delivery</legend><div className="step"><Button aria-label="Fewer packs" onClick={() => setQty(Math.max(1, qty - 1))}>−</Button><output>{qty}</output><Button aria-label="More packs" onClick={() => setQty(Math.min(200, qty + 1))}>+</Button></div></fieldset>
    <fieldset><legend>How often</legend><div className="pick">{Object.entries(FREQ).map(([k, f]) => <Button key={k} aria-pressed={k === pattern} onClick={() => setPattern(k)}>{f[0]}</Button>)}</div></fieldset>
    <div className="sum"><div><b className="big">{rs(p.price * qty * n)}</b><span className="hint">for {words}</span></div><Button main onClick={start}>{!IN_APP ? 'Get the app to subscribe' : home.settings.orderingOpen ? 'Subscribe' : 'Open an account'}</Button></div>
  </div>;
}

export function Home() {
  const { home, install } = useApp(), s = home.settings, stops = home.areas.filter(a => a.stop);
  const ios = /iPhone|iPad/.test(navigator.userAgent), installed = matchMedia('(display-mode: standalone)').matches;
  return <>
    <div className="band hero"><div className="wrap"><div className="say"><h1>Village milk tonight, at your home by morning</h1>
      <p>We collect milk from village farmers in Gop at night, chill it at the farm and bring it to Bhubaneswar in our milk ATM tanker, Aama Gaon Khira. Subscribe to milk and paneer, and stop whenever you like.</p>
      <p className="glow">{s.orderingOpen ? `Order by ${hour(s.cutoffHour)} for the next day.${s.slot ? ` We deliver from ${s.slot}.` : ''}` : 'Deliveries have not started yet. Get the app now and subscribe as soon as ordering opens.'}</p></div><Planner key={home.products.length} /></div><Scene /></div>
    <div className="wrap strip"><h2>From the farmer to your home</h2><ol className="steps">{[
      ['Night collection', 'Farmers in Gop and nearby villages milk in the evening. We collect it in covered steel cans.'],
      ['Tested', "Each farmer's milk is measured and tested for fat and SNF. Better milk earns the farmer more. Milk that fails is turned away."],
      ['Chilled at the farm', 'Accepted milk goes straight into our cooler and stays cold through the night. Some of it becomes paneer.'],
      ['Bhubaneswar by morning', 'Our Aama Gaon Khira tanker brings it to your door, or you fill your own can at its stop.']].map(([h, t]) => <li key={h}><h3>{h}</h3><p>{t}</p></li>)}</ol></div>
    {stops.length > 0 && <div className="tint"><div className="wrap strip split"><div><h2>Look for the Aama Gaon Khira tanker</h2><p>That is our mobile milk ATM. Choose pickup in your account and we keep your milk ready at your stop.</p></div>
      <div>{stops.map(a => <Row key={a.id}><div><b>{a.name}</b><br />{a.stop}</div><b>{a.time || 'Time to be announced'}</b></Row>)}{DEMO && <p className="hint">Sample stops and times.</p>}</div></div></div>}
    <div className="wrap strip split"><h2>Prepaid, and always in your control</h2><dl>{[
      ['Skip a day or go away', `Change, skip or pause a delivery until ${hour(s.cutoffHour)} the day before. Deliveries start again by themselves when you are back.`],
      ['Pay from your wallet', 'Add money by UPI or cash. Each delivery is paid from it, and a delivery we miss is credited back. If money runs out, we hold your milk until you add more.'],
      ['Order extra', 'Add milk or paneer for a festival or guests on any open day.'],
      ['Unsubscribe any time', 'End a subscription in your account with no notice period. Ask us and we refund the money left in your wallet.']].map(([h, t]) => <div key={h}><dt>{h}</dt><dd>{t}</dd></div>)}</dl></div>
    <div className="note"><div className="wrap">{s.milkNote}</div></div>
    <div className="wrap strip split"><div><h2>Shops, hostels and housing societies</h2></div><div className="stack"><p>Open one account for a shop or a whole society and order up to 200 packs at a time. We can only accept what the day's milk allows, and you will see that before you confirm.</p>{!home.user && <div><a className="btn main" href={IN_APP ? '#join' : '#start'}>{IN_APP ? 'Open an account' : 'Get the app'}</a></div>}</div></div>
    {!installed && <div className="tint"><div className="wrap strip phone"><img src="icon-192.png" alt="" /><div><h2>Everything happens in the app</h2><p>{DEMO ? 'Customers and farmers use the phone app. On the real website, an ordinary browser shows only this page and how to install the app.' : ios ? 'Tap Share in Safari, then Add to Home Screen. It opens full screen like any other app.' : 'Subscribe, skip days and top up your wallet in the app. It installs from this page and opens from its own icon.'}</p></div>{install && <Button main onClick={install}>Install the app</Button>}</div></div>}
  </>;
}

export function PersonFields({ p = {} }) {
  const { home } = useApp();
  return <><Field label="Name" name="name" value={p.name} required maxLength="80" autoComplete="name" /><Field label="This account is for" name="type" value={p.type || 'home'} options={Object.entries(TYPES)} />
    <Field wide label="Flat or house number and street" name="address" value={p.address} required maxLength="200" autoComplete="street-address" /><Field label="Landmark (if it helps us)" name="landmark" value={p.landmark} maxLength="120" />
    <Field label="Your area" name="areaId" value={p.areaId} required options={[['', 'Choose'], ...home.areas.map(a => [a.id, a.name])]} />
    <Field label="How you get it" name="mode" value={p.mode || 'door'} options={[['door', 'Bring it to my door'], ...(home.areas.some(a => a.stop) ? [['atm', 'I collect from the milk ATM']] : [])]} /></>;
}
export function Join() {
  const { home, refresh, wish, setWish } = useApp();
  // After registering, the subscription form opens by itself.
  const done = () => { if (!wish && home.products.length) setWish({ productId: (home.products[1] || home.products[0]).id, qty: 1, pattern: 'daily', days: [] }); return refresh(); };
  return <div className="band"><div className="wrap narrow"><h1>Open an account</h1><p>We need your address to plan the milk ATM's route.{DEMO && ' This is a demo, so use made-up details.'}</p>
    <div className="card"><Form plain action="signup" button="Open account" done={done}><PersonFields /><Field label="Mobile number" name="phone" type="tel" required autoComplete="tel" />{!DEMO && <Field label="Password (8 characters or more)" name="password" type="password" minLength="8" required autoComplete="new-password" />}</Form></div>
    {!DEMO && <p>Already have an account? <a href="#sign-in">Sign in</a></p>}</div></div>;
}
export function SignIn() {
  const { refresh } = useApp();
  return <div className="band"><div className="wrap narrow"><h1>{IN_APP ? 'Sign in' : 'Staff sign in'}</h1>{DEMO
    ? <><p>In the demo you can go straight in. The real website asks for a mobile number and password.</p><div className="acts">{[['customer', 'Customer'], ['farmer', 'Farmer'], ['staff', 'Collection centre'], ['admin', 'Dairy admin']].map(([r, t]) => <Button key={r} onClick={() => { viewAs(r); refresh(); }}>{t}</Button>)}</div></>
    : <><p>{IN_APP ? 'For customers and farmers.' : 'For the collection centre and the dairy admin.'}</p><div className="card"><Form plain action="login" button="Sign in" done={refresh}><Field label="Mobile number" name="phone" type="tel" required autoComplete="username" /><Field label="Password" name="password" type="password" required autoComplete="current-password" /></Form></div>
      <p>{IN_APP ? <>New customer? <a href="#join">Open an account</a>. Farmers get their login from the dairy. Forgot your password? Call us for a new one.</> : <>Customers and farmers use the phone app. <a href="#start">Get the app</a></>}</p></>}</div></div>;
}
