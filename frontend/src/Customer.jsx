import { useEffect, useRef, useState } from 'react';
import { DEMO } from './api.js';
import { PersonFields } from './Home.jsx';
import { Button, Field, Form, Loading, Num, PATTERNS, Page, PasswordForm, Row, Section, Tag, Tick, WEEK, amount, day, fmt, hour, often, plus, rs, useApp, useData } from './ui.jsx';

const STATUS = { scheduled: ['wait', 'Coming'], delivered: ['good', 'Delivered'], missed: ['bad', 'Not delivered'], cancelled: ['', 'Cancelled'], held: ['bad', 'On hold'] };
const PAID = { confirmed: ['good', 'Received'], pending: ['wait', 'Checking'], rejected: ['bad', 'Not found'] };

function SubscriptionForm({ sub, first, close, done }) {
  const { home } = useApp(), [pattern, setPattern] = useState(sub.pattern), box = useRef();
  useEffect(() => { box.current.scrollIntoView({ block: 'center' }); }, []);
  return <div ref={box}><Form action="saveSub" button="Save subscription" ok="Subscription saved" extra={sub.id ? { id: sub.id } : {}} cancel={close} done={done}>
    <h3 className="wide">{sub.id ? 'Change this subscription' : 'New subscription'}</h3>
    <Field label="Pack" name="productId" value={sub.productId} options={home.products.map(p => [p.id, `${p.name}, ${rs(p.price)}`])} /><Field label="Packs each delivery" name="qty" type="number" min="1" max="200" value={sub.qty} required />
    <Field label="How often" name="pattern" value={pattern} options={Object.entries(PATTERNS)} onChange={e => setPattern(e.target.value)} /><Field label="Starts on" name="start" type="date" min={sub.id ? undefined : first} value={sub.start || first} required />
    {pattern === 'days' && <div className="ticks wide">{WEEK.map((w, i) => <Tick key={w} label={w} name="days" value={i} defaultChecked={sub.pattern === 'days' && sub.days.includes(i)} />)}</div>}</Form></div>;
}
function Day({ d, act }) {
  const text = d.held ? 'On hold' : amount(d) || (d.paused && d.plan ? 'Paused' : d.skipped ? 'Skipped' : 'None');
  const inside = <><span>{fmt(d.date, { weekday: 'short' })}</span><b>{fmt(d.date, { day: 'numeric' })}</b><span>{text}</span></>, look = d.held ? 'hold' : amount(d) ? 'milk' : d.plan ? 'off' : '';
  if (d.locked || !d.plan || d.paused) return <div className={look + (d.locked ? ' shut' : '')}>{inside}</div>;
  return <button className={look} aria-label={`${d.skipped ? 'Bring back' : 'Skip'} ${day(d.date)}`} onClick={() => act('skip', { date: d.date, on: !d.skipped }, d.skipped ? `${day(d.date)} is back on` : `${day(d.date)} skipped`)}>{inside}</button>;
}
export default function Customer() {
  const { home, ask, wish, setWish, refresh } = useApp(), [v, act, reload] = useData('me'), [edit, setEdit] = useState(() => home.settings.orderingOpen && wish);
  useEffect(() => { setWish(null); }, [setWish]);
  if (!v) return <Loading />;
  const { days, subs, orders, payments, profile: p, wallet, lowOn, first } = v, s = home.settings, open = s.orderingOpen, area = home.areas.find(a => String(a.id) === String(p.areaId)) || {};
  const next = days.find(d => amount(d) && !(d.date === home.today && orders.some(o => o.date === d.date && o.status !== 'scheduled')));
  const checking = payments.filter(x => x.status === 'pending').reduce((a, x) => a + x.amount, 0), save = async () => { setEdit(null); await reload(); };
  const products = home.products.map(x => [x.id, `${x.name}, ${rs(x.price)}`]);
  return <Page title={next ? `${amount(next)} coming ${next.date === home.today ? 'today' : day(next.date)}` : `Welcome, ${p.name.split(' ')[0]}`} note={p.mode === 'atm' && area.stop ? `Collect at the Aama Gaon Khira milk ATM: ${[area.name, area.stop, area.time].filter(Boolean).join(', ')}` : `To your door: ${p.address}`} side={<div className="purse"><b>{rs(wallet)}</b>in your wallet</div>}>
    {lowOn && <div className="note card"><p><b>{wallet > 0 ? `Your wallet runs out before ${day(lowOn)}.` : 'Your wallet is empty.'}</b> Add money before {hour(s.cutoffHour)} on {day(plus(lowOn, -1))}, or we hold that delivery.</p></div>}
    <Section id="s-days" title="Next two weeks" note={subs.length ? `Tap a blue day to skip it. Changes are open from ${day(first)}.` : 'Your deliveries will show here once you subscribe or place an order.'}><div className="days">{days.map(d => <Day key={d.date} d={d} act={act} />)}</div></Section>
    <Section id="s-subs" title="Your subscriptions"><div>{subs.map(x => { const pr = home.products.find(q => String(q.id) === String(x.productId)); return <Row key={x.id}><div><b>{x.qty} × {pr ? pr.name : 'Product no longer sold'}</b><br />{often(x)}, {x.start >= home.today ? 'starts' : 'since'} {day(x.start)}</div><div className="acts"><Button onClick={() => setEdit(x)}>Change</Button><Button onClick={async () => { if (await ask('Unsubscribe?', `Deliveries stop from ${day(first)}. The money left stays in your wallet, or ask us for a refund.`, 'Unsubscribe')) act('endSub', { id: x.id }, 'Unsubscribed'); }}>Unsubscribe</Button></div></Row>; })}{!subs.length && <p>You have no subscription yet.</p>}</div>
      {edit ? <SubscriptionForm key={edit.id || 'new'} sub={edit} first={first} close={() => setEdit(null)} done={save} /> : open ? <div><Button main onClick={() => setEdit({ productId: home.products[0]?.id, qty: 1, pattern: 'daily', days: [] })}>Subscribe</Button></div> : <p><b>Ordering has not opened yet.</b> Your account is ready.</p>}</Section>
    <div className="cols"><Section title="Order extra"><Form action="placeOrder" button="Place order" ok="Order placed" done={reload}><Field wide label="Pack" name="productId" options={products} value={products[0]?.[0]} /><Field label="Packs" name="qty" type="number" min="1" max="200" value="1" required /><Field label="Deliver on" name="date" type="date" min={first} max={plus(first, 13)} value={first} required /></Form></Section>
      <Section title="Going away">{p.pause && p.pause.to >= home.today ? <div className="panel stack"><p>Deliveries are paused from {day(p.pause.from)} to {day(p.pause.to)}.</p><div><Button onClick={() => act('unpause', {}, 'Deliveries start again')}>Start deliveries again</Button></div></div> : <Form action="pause" button="Pause deliveries" ok="Deliveries paused" done={reload}><Field label="First day away" name="from" type="date" min={first} required /><Field label="Last day away" name="to" type="date" min={first} required /></Form>}</Section></div>
    <div className="cols"><Section id="s-wallet" title="Your wallet"><p><b className="big">{rs(wallet)}</b> ready to use{checking > 0 && `. ${rs(checking)} is waiting for the dairy to check.`}</p>
      {open && (s.upi ? <><p>To add money, pay to UPI ID <b>{s.upi}</b>{(DEMO || s.pilot) && ' (testing, do not pay)'}, then send us the reference number.</p><Form action="reportPayment" button="Send payment details" ok="Payment sent for checking" done={reload}><Num label="Amount paid (₹)" name="amount" min="1" required /><Field label="UPI reference number" name="ref" maxLength="40" required /></Form></> : <p>To add money, pay cash to the delivery person.</p>)}
      <div>{payments.map(x => <Row key={x.id}><div>{day(x.at.slice(0, 10))}, {x.method}</div><Tag tone={PAID[x.status][0]}>{PAID[x.status][1]}</Tag><b>{rs(x.amount)}</b></Row>)}</div></Section>
      <Section title="Deliveries"><div>{orders.map(o => <Row key={o.id}><div><b>{day(o.date)}</b><br />{o.items.map(i => `${i.qty} × ${i.name}`).join(', ')}</div><Tag tone={STATUS[o.status][0]}>{STATUS[o.status][1]}</Tag><b>{rs(o.amount)}</b>{o.kind === 'once' && o.status === 'scheduled' && o.date >= first && <Button onClick={async () => { if (await ask('Cancel this order?', 'We will not bring it, and the money goes back to your wallet.', 'Cancel order')) act('cancelOrder', { id: o.id }, 'Order cancelled'); }}>Cancel</Button>}</Row>)}{!orders.length && <p>No deliveries yet.</p>}</div></Section></div>
    <Section id="s-me" title="Your details"><Form key={JSON.stringify(p)} action="saveProfile" button="Save details" ok="Details saved" main={false} done={async () => { await reload(); await refresh(); }}><PersonFields p={p} /></Form></Section>{!DEMO && <PasswordForm />}
    <nav className="bar" aria-label="My milk">{[['s-days', 'Calendar'], ['s-subs', 'Subscribe'], ['s-wallet', 'Wallet'], ['s-me', 'Details']].map(([id, t]) => <button key={id} onClick={() => document.getElementById(id).scrollIntoView({ behavior: matchMedia('(prefers-reduced-motion:reduce)').matches ? 'auto' : 'smooth' })}>{t}</button>)}</nav>
  </Page>;
}
