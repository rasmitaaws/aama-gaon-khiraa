import { DEMO } from './api.js';
import { Facts, Loading, Page, PasswordForm, Row, Section, Tag, day, lit, priceRule, rateOf, rs, useData } from './ui.jsx';

export default function Farmer() {
  const [v] = useData('supply');
  if (!v) return <Loading />;
  const { farmer: f, chart: c, month, due, milk, bills, limits } = v;
  return <Page title={`${rs(due)} to come`} note={`${f.name}, farmer number ${f.code}, ${f.village}`}>
    <Facts items={[[lit(month.litres), 'accepted this month'], [month.fat + '%', 'average fat'], [month.snf + '%', 'average SNF']]} />
    <Section title="Price for your milk" note={priceRule(c)}><div className="rates">{[-.5, -.2, 0, .3, .6].map(x => +(c.baseFat + x).toFixed(1)).map(x => <div key={x}>{x}% fat<b>{rs(rateOf(c, x, c.baseSnf))}</b></div>)}</div><p className="hint">Prices shown at {c.baseSnf}% SNF.{limits.fat > 0 && ` We accept milk with ${limits.fat}% fat or more.`}</p></Section>
    <div className="cols"><Section title="Your milk"><div>{milk.map(m => <Row key={m.id}><div><b>{day(m.date)}, {lit(m.litres)}</b><br />{m.fat}% fat, {m.snf}% SNF{m.accepted && `, ${rs(m.rate)} a litre`}</div>{m.accepted ? <b>{rs(m.amount)}</b> : <Tag tone="bad">Rejected</Tag>}</Row>)}{!milk.length && <p>No milk recorded yet.</p>}</div></Section>
      <Section title="Your bills"><div>{bills.map(b => <Row key={b.id}><div><b>No. {b.no}, {lit(b.litres)}</b><br />{day(b.from)} to {day(b.to)}{b.deduction > 0 && <><br />{rs(b.deduction)} cut: {b.reason}</>}{b.status === 'paid' && <><br />Paid {day(b.paidOn)}, {b.method} {b.ref}</>}</div><Tag tone={b.status === 'paid' ? 'good' : 'wait'}>{b.status === 'paid' ? 'Paid' : 'To be paid'}</Tag><b>{rs(b.amount - b.deduction)}</b></Row>)}{!bills.length && <p>No bills yet.</p>}</div></Section></div>
    {!DEMO && <PasswordForm />}
  </Page>;
}
