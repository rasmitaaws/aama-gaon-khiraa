/* The same rules as the Java backend, in the browser, for the demo only. The real website never loads this file. */
(function (root) {
  class UserError extends Error {}
  const fail = m => { throw new UserError(m); };
  const COLLECTIONS = ['users', 'subs', 'orders', 'payments', 'farmers', 'milk', 'bills', 'commissions', 'dispatches', 'products', 'areas', 'settings'];
  const DAY = 864e5;
  const addDays = (d, n) => new Date(Date.parse(d + 'T00:00:00Z') + n * DAY).toISOString().slice(0, 10);
  const weekday = d => new Date(d + 'T00:00:00Z').getUTCDay();
  const dayNo = d => Date.parse(d + 'T00:00:00Z') / DAY;
  const round = (n, p = 2) => Math.round(n * 10 ** p) / 10 ** p;

  const DEFAULT_SETTINGS = {
    id: 'main', orderingOpen: false, dailyLimit: 200, paneerLimit: 15, tankLitres: 1000, cutoffHour: 18, slot: '',
    phone: '', upi: '', fssai: '', minFat: 0, minSnf: 0, maxTemp: 0,
    baseRate: 0, collectorRate: 0, baseFat: 4, baseSnf: 8.5, fatStep: 50, snfStep: 25,   // set in Setup lockedThrough: '',
    milkNote: 'This is chilled raw milk. Boil it before drinking.'
  };

  function create(S, save, clock = () => Date.now()) {
    for (const c of COLLECTIONS) S[c] = S[c] || [];
    const put = (c, doc) => { if (!S[c].includes(doc)) S[c].push(doc); save(c, doc); return doc; };
    const id = p => p + '_' + (root.crypto && root.crypto.randomUUID ? root.crypto.randomUUID().slice(0, 13) : Math.random().toString(36).slice(2, 12));
    const find = (c, i, what) => S[c].find(x => x.id === i) || fail(what + ' not found. Refresh the page and try again.');

    if (!S.settings.length) {
      put('settings', { ...DEFAULT_SETTINGS });
      // Milk sells at ₹70 a litre.
      put('products', { id: 'milk-500', name: 'Village milk, 500 ml', kind: 'milk', size: 0.5, price: 3500, active: true });
      put('products', { id: 'milk-1000', name: 'Village milk, 1 litre', kind: 'milk', size: 1, price: 7000, active: true });
      // Paneer has no price in the plans, so it stays off sale until the owner sets one.
      put('products', { id: 'paneer-200', name: 'Paneer, 200 g', kind: 'paneer', size: 0.2, price: 0, active: false });
      put('products', { id: 'paneer-500', name: 'Paneer, 500 g', kind: 'paneer', size: 0.5, price: 0, active: false });
      put('areas', { id: 'bbsr', name: 'Bhubaneswar', stop: '', time: '', active: true });
    }
    const set = () => S.settings[0];

    /* ---------- time ---------- */
    const ist = () => new Date(clock() + 5.5 * 36e5).toISOString();
    const today = () => ist().slice(0, 10);
    const lock = () => {                         // last date that can no longer be changed
      const l = +ist().slice(11, 13) >= set().cutoffHour ? addDays(today(), 1) : today();
      return set().lockedThrough > l ? set().lockedThrough : l;
    };

    /* ---------- validation ---------- */
    const text = (v, label, max = 120, need = true) => {
      v = String(v ?? '').trim();
      if (need && !v) fail(`Enter ${label}.`);
      if (v.length > max) fail(`Keep ${label} under ${max} characters.`);
      return v;
    };
    const num = (v, label, min, max, whole) => {
      if (v === '' || v == null) fail(`Enter ${label}.`);
      v = Number(v);
      if (!Number.isFinite(v) || v < min || v > max || (whole && !Number.isInteger(v))) fail(`Enter ${label} between ${min} and ${max}${whole ? ', as a whole number' : ''}.`);
      return v;
    };
    const paise = (v, label, max = 1e6) => Math.round(num(v, label, 0.01, max) * 100);
    const date = (v, label = 'a date') => /^\d{4}-\d\d-\d\d$/.test(v || '') && !isNaN(Date.parse(v)) && addDays(v, 0) === v ? v : fail(`Choose ${label}.`);
    const phone = v => { v = String(v ?? '').replace(/\D/g, '').replace(/^(91|0)(?=\d{10}$)/, ''); return /^[6-9]\d{9}$/.test(v) ? v : fail('Enter a 10-digit Indian mobile number.'); };

    /* ---------- planning ---------- */
    const dueOn = (s, d) => {
      if (!s.active || d < s.start) return false;
      const p = S.products.find(p => p.id === s.productId);
      if (!p || !p.active) return false;
      if (s.pattern === 'alternate') return (dayNo(d) - dayNo(s.start)) % 2 === 0;
      if (s.pattern === 'days') return s.days.includes(weekday(d));
      return true;
    };
    const away = (u, d) => u.skips.includes(d) || !!(u.pause && d >= u.pause.from && d <= u.pause.to);
    const line = (p, qty) => ({ productId: p.id, name: p.name, kind: p.kind, size: p.size, qty, price: p.price });
    const weigh = (items, kind) => round(items.reduce((a, i) => a + (i.kind === kind ? i.size * i.qty : 0), 0));
    const totals = items => ({ litres: weigh(items, 'milk'), kg: weigh(items, 'paneer'), amount: items.reduce((a, i) => a + i.price * i.qty, 0) });
    const planItems = (u, d) => u.active && !away(u, d)
      ? S.subs.filter(s => s.userId === u.id && dueOn(s, d)).map(s => line(S.products.find(p => p.id === s.productId), s.qty)) : [];
    const planOrders = d => {
      const have = new Set(S.subs.filter(s => s.active).map(s => s.userId));
      return S.users.filter(u => have.has(u.id)).map(u => ({ u, items: planItems(u, d) })).filter(x => x.items.length)
        .map(({ u, items }) => ({ id: 'plan-' + d + '-' + u.id, userId: u.id, date: d, kind: 'plan', status: 'planned', items, ...totals(items) }));
    };
    const onDate = d => S.orders.filter(o => o.date === d && o.status !== 'cancelled');
    const dayOrders = d => d > lock() ? [...onDate(d), ...planOrders(d)] : onDate(d);
    const load = d => dayOrders(d).reduce((a, o) => o.status === 'held' ? a : { litres: round(a.litres + o.litres), kg: round(a.kg + o.kg) }, { litres: 0, kg: 0 });

    /* Prepaid wallet: money received, less every order that is on its way or delivered.
       A missed, cancelled or held order gives its money back by itself. */
    const counts = o => o.status === 'scheduled' || o.status === 'delivered';
    const wallet = uid => S.payments.reduce((a, p) => a + (p.userId === uid && p.status === 'confirmed' ? p.amount : 0), 0)
      - S.orders.reduce((a, o) => a + (o.userId === uid && counts(o) ? o.amount : 0), 0);

    // Turn plans into firm orders once the change deadline has passed. Without enough money the order is held.
    function closeDays() {
      const L = lock(), from = set().lockedThrough;
      if (from === L) return;
      for (let d = from ? addDays(from, 1) : L; d <= L; d = addDays(d, 1))
        for (const o of planOrders(d)) if (!S.orders.some(x => x.id === o.id)) put('orders', { ...o, status: wallet(o.userId) >= o.amount ? 'scheduled' : 'held' });
      set().lockedThrough = L; save('settings', set());
    }

    // Apply a change only if no day in the next 30 goes over the daily limit because of it.
    function withinLimit(apply, undo) {
      const days = Array.from({ length: 30 }, (_, i) => addDays(lock(), i + 1));
      const before = days.map(load); apply(); const after = days.map(load);
      for (const [k, max, what, unit] of [['litres', set().dailyLimit, 'milk', 'litres'], ['kg', set().paneerLimit, 'paneer', 'kg']]) {
        const i = days.findIndex((_, i) => after[i][k] > max && after[i][k] > before[i][k]);
        if (i >= 0) { undo(); fail(`We don't have enough ${what} on ${days[i]} for this. ${Math.max(0, round(max - before[i][k]))} ${unit} are still free that day. Try a smaller quantity or another day.`); }
      }
    }
    const change = (c, doc, next) => {
      const old = { ...doc }, isNew = !S[c].includes(doc);
      withinLimit(() => { if (isNew) S[c].push(doc); Object.assign(doc, next); }, () => { if (isNew) S[c].splice(S[c].indexOf(doc), 1); else Object.assign(doc, old); });
      save(c, doc);
    };
    const openForOrders = () => set().orderingOpen || fail('Ordering has not opened yet. Your account is ready, so check back soon.');

    /* ---------- money ---------- */
    /* Price paid to farmers: the base rate, plus or minus a step for every 0.1% of fat and SNF. */
    const milkRate = (fat, snf) => { const s = set(); return Math.max(0, Math.round(s.baseRate + (fat - s.baseFat) * 10 * s.fatStep + (snf - s.baseSnf) * 10 * s.snfStep)); };
    const avg = (ms, k) => { const l = ms.reduce((a, m) => a + m.litres, 0); return l ? round(ms.reduce((a, m) => a + m[k] * m.litres, 0) / l) : 0; };
    const unpaid = uid => S.milk.filter(m => m.accepted && m.collectorId === uid && m.commission && !m.commissionId);
    const owed = uid => { const l = unpaid(uid); return { litres: round(l.reduce((a, m) => a + m.litres, 0)), amount: l.reduce((a, m) => a + m.commission, 0) }; };
    const inTank = () => round(S.milk.reduce((a, m) => a + (m.accepted ? m.litres : 0), 0) - S.dispatches.reduce((a, d) => a + d.litres - d.returned, 0));

    /* ---------- actions ---------- */
    const where = d => {
      const a = S.areas.find(a => a.id === d.areaId && a.active) || fail('Choose your area.'), mode = d.mode === 'atm' ? 'atm' : 'door';
      if (mode === 'atm' && !a.stop) fail('The milk ATM has no stop in this area yet. Choose home delivery.');
      return { areaId: a.id, mode };
    };
    const profile = d => ({
      name: text(d.name, 'your name', 80), type: ['home', 'shop', 'society'].includes(d.type) ? d.type : 'home',
      address: text(d.address, 'your flat or house number and street', 200), landmark: text(d.landmark, 'the landmark', 120, false),
      ...where(d)
    });
    const pub = {
      home(u) {
        const { phone, upi, fssai, milkNote, orderingOpen, cutoffHour, slot } = set();
        return { user: u ? { id: u.id, name: u.name, role: u.role, phone: u.phone } : null, products: S.products.filter(p => p.active), areas: S.areas.filter(a => a.active),
          settings: { phone, upi, fssai, milkNote, orderingOpen, cutoffHour, slot }, today: today(), first: addDays(lock(), 1) };
      }
    };
    const mine = (u, c, i, w) => { const x = find(c, i, w); return x.userId === u.id ? x : fail(w + ' not found.'); };
    const customer = {
      me(u) {
        const L = lock(), days = Array.from({ length: 14 }, (_, i) => {
          const d = addDays(today(), i), locked = d <= L;
          const os = locked ? onDate(d).filter(o => o.userId === u.id) : [...onDate(d).filter(o => o.userId === u.id), ...planOrders(d).filter(o => o.userId === u.id)];
          const would = !locked && S.subs.some(s => s.userId === u.id && dueOn(s, d));
          return { date: d, locked, ...totals(os.filter(o => o.status !== 'held').flatMap(o => o.items)), held: os.some(o => o.status === 'held'), skipped: would && away(u, d), paused: !!(u.pause && d >= u.pause.from && d <= u.pause.to), plan: would };
        });
        let left = wallet(u.id), lowOn = '';
        for (let i = 1; i <= 30 && !lowOn; i++) { const d = addDays(L, i); for (const o of planOrders(d)) if (o.userId === u.id && (left -= o.amount) < 0) lowOn = d; }
        return { profile: u, days, first: addDays(L, 1), wallet: wallet(u.id), lowOn, subs: S.subs.filter(s => s.userId === u.id && s.active),
          orders: S.orders.filter(o => o.userId === u.id).sort((a, b) => b.date.localeCompare(a.date)).slice(0, 60),
          payments: S.payments.filter(p => p.userId === u.id).sort((a, b) => b.at.localeCompare(a.at)).slice(0, 30) };
      },
      saveProfile(u, d) { Object.assign(u, profile(d)); save('users', u); },
      saveSub(u, d) {
        openForOrders();
        const p = S.products.find(p => p.id === d.productId && p.active) || fail('Choose a pack size.');
        const old = d.id ? mine(u, 'subs', d.id, 'Plan') : null;
        if (old && !old.active) fail('This plan has ended. Start a new one.');
        const pattern = ['daily', 'alternate', 'days'].includes(d.pattern) ? d.pattern : fail('Choose how often you want milk.');
        const days = pattern === 'days' ? [...new Set([].concat(d.days ?? []).map(Number))].filter(n => n >= 0 && n < 7 && Number.isInteger(n)).sort() : [];
        if (pattern === 'days' && !days.length) fail('Choose at least one day of the week.');
        const start = date(d.start, 'a start date'), first = addDays(lock(), 1);
        if (!(old && old.start === start) && (start < first || start > addDays(first, 29))) fail(`Choose a start date from ${first} to ${addDays(first, 29)}.`);
        const doc = old || { id: id('sub'), userId: u.id, active: true };
        change('subs', doc, { productId: p.id, qty: num(d.qty, 'a quantity', 1, 200, true), pattern, days, start });
      },
      endSub(u, d) { const s = mine(u, 'subs', d.id, 'Plan'); s.active = false; save('subs', s); },
      skip(u, d) {
        const x = date(d.date);
        if (x <= lock()) fail('It is too late to change this delivery. Call us instead.');
        if (x > addDays(today(), 60)) fail('Choose a date in the next 60 days.');
        const keep = u.skips.filter(s => s !== x && s >= today());
        change('users', u, { skips: d.on ? [...keep, x] : keep });
      },
      pause(u, d) {
        const from = date(d.from, 'the first day away'), to = date(d.to, 'the last day away');
        if (from <= lock()) fail(`The earliest you can pause is ${addDays(lock(), 1)}.`);
        if (to < from) fail('The last day must be on or after the first day.');
        if (to > addDays(from, 180)) fail('Pause for up to 180 days. End the plan if you will be away longer.');
        change('users', u, { pause: { from, to } });
      },
      unpause(u) { change('users', u, { pause: null }); },
      placeOrder(u, d) {
        openForOrders();
        const p = S.products.find(p => p.id === d.productId && p.active) || fail('Choose a pack size.');
        const on = date(d.date, 'a delivery date');
        if (on <= lock() || on > addDays(lock(), 14)) fail(`Choose a delivery date from ${addDays(lock(), 1)} to ${addDays(lock(), 14)}.`);
        const items = [line(p, num(d.qty, 'a quantity', 1, 200, true))], left = wallet(u.id), cost = totals(items).amount;
        if (left < cost) fail(`This costs ₹${cost / 100} and your wallet has ₹${Math.max(0, left) / 100}. Add money first.`);
        change('orders', { id: id('ord') }, { userId: u.id, date: on, kind: 'once', status: 'scheduled', items, ...totals(items) });
      },
      cancelOrder(u, d) {
        const o = mine(u, 'orders', d.id, 'Order');
        if (o.kind !== 'once' || o.status !== 'scheduled' || o.date <= lock()) fail('It is too late to cancel this order. Call us instead.');
        o.status = 'cancelled'; save('orders', o);
      },
      reportPayment(u, d) {
        openForOrders();
        const ref = text(d.ref, 'the UPI reference number', 40);
        if (S.payments.some(p => p.ref.toLowerCase() === ref.toLowerCase() && p.status !== 'rejected' && p.method === 'UPI')) fail('This reference number has already been sent.');
        put('payments', { id: id('pay'), userId: u.id, amount: paise(d.amount, 'the amount paid'), method: 'UPI', ref, status: 'pending', at: ist() });
      }
    };

    const nextCode = () => S.farmers.reduce((a, f) => Math.max(a, f.code), 0) + 1;
    const farmer = d => ({ name: text(d.name, "the farmer's name", 80), village: text(d.village, 'the village', 80), phone: d.phone ? phone(d.phone) : '', payTo: text(d.payTo, 'the UPI ID or bank details', 120, false) });
    const farmerSide = {
      supply(u) {
        const f = S.farmers.find(f => f.id === u.farmerId) || fail('Your farmer record is missing. Call the dairy.'), ms = S.milk.filter(m => m.farmerId === f.id && !m.voided), s = set();
        const month = ms.filter(m => m.accepted && m.date >= today().slice(0, 8) + '01'), bills = S.bills.filter(b => b.farmerId === f.id).sort((a, b) => b.no - a.no);
        return { farmer: f, chart: { baseRate: s.baseRate, baseFat: s.baseFat, baseSnf: s.baseSnf, fatStep: s.fatStep, snfStep: s.snfStep }, limits: { fat: s.minFat, snf: s.minSnf, temp: s.maxTemp },
          month: { litres: round(month.reduce((a, m) => a + m.litres, 0)), fat: avg(month, 'fat'), snf: avg(month, 'snf') }, due: ms.reduce((a, m) => a + (m.accepted && !m.billId ? m.amount : 0), 0) + bills.reduce((a, b) => a + (b.status === 'due' ? b.amount : 0), 0),
          milk: ms.sort((a, b) => (b.date + b.time).localeCompare(a.date + a.time)).slice(0, 60), bills: bills.slice(0, 24) };
      }
    };
    const who = u => { const a = S.areas.find(a => a.id === u.areaId); return { id: u.id, name: u.name, phone: u.phone, type: u.type, address: u.address, landmark: u.landmark, mode: u.mode, areaId: u.areaId, area: a ? a.name : 'No area', active: u.active }; };
    const byName = (a, b) => a.name.localeCompare(b.name);
    const admin = {
      day(_, d) {
        const on = d.date ? date(d.date) : today(), s = set();
        const orders = dayOrders(on).map(o => ({ ...o, customer: who(S.users.find(u => u.id === o.userId)) }));
        return { date: on, today: today(), locked: on <= lock(), orders, limit: s.dailyLimit, paneerLimit: s.paneerLimit, cutoffHour: s.cutoffHour, tank: inTank(),
          week: Array.from({ length: 7 }, (_, i) => { const x = addDays(today(), i); return { date: x, ...load(x) }; }),
          pendingPayments: S.payments.filter(p => p.status === 'pending').length,
          todo: [!s.orderingOpen && 'Open ordering when you are ready to deliver', !s.baseRate && 'Set the milk price for farmers and the collector commission', !s.phone && 'Add the phone number customers should call', !s.upi && 'Add your UPI ID', !s.fssai && 'Add your FSSAI licence or registration number'].filter(Boolean) };
      },
      mark(_, d) {
        if (!['scheduled', 'delivered', 'missed'].includes(d.status)) fail('Choose delivered or missed.');
        const os = [].concat(d.ids).map(i => find('orders', i, 'Order'));
        for (const o of os) { if (o.date > today() && d.status !== 'scheduled') fail('You can mark a delivery only on its day or later.'); if (o.status === 'cancelled') fail('This order was cancelled.'); }
        const need = {}; for (const o of os) if (!counts(o) && d.status !== 'missed') need[o.userId] = (need[o.userId] || 0) + o.amount;
        for (const i in need) if (wallet(i) < need[i]) fail(`${S.users.find(u => u.id === i).name} does not have enough money in the wallet for this.`);
        for (const o of os) { o.status = d.status; save('orders', o); }
      },
      customers() {
        return { customers: S.users.filter(u => u.role === 'customer').sort(byName).map(u => ({ ...who(u), wallet: wallet(u.id), pause: u.pause,
          plans: S.subs.filter(s => s.userId === u.id && s.active).map(s => ({ ...s, name: (S.products.find(p => p.id === s.productId) || {}).name })) })) };
      },
      setCustomer(_, d) { const u = find('users', d.id, 'Customer'); if (u.role !== 'customer') fail('This is not a customer account.'); if (d.active) change('users', u, { active: true }); else { u.active = false; save('users', u); } },
      payments() {
        const name = i => (S.users.find(u => u.id === i) || {}).name;
        const cs = S.users.filter(u => u.role === 'customer').sort(byName).map(u => ({ id: u.id, name: u.name, phone: u.phone, wallet: wallet(u.id) }));
        return { payments: S.payments.map(p => ({ ...p, name: name(p.userId) })).sort((a, b) => b.at.localeCompare(a.at)).slice(0, 200), customers: cs };
      },
      addPayment(_, d) {
        const u = find('users', d.userId, 'Customer');
        let amount = paise(d.amount, 'the amount');
        if (d.method === 'Refund') { if (amount > wallet(u.id)) fail(`The wallet has only ₹${Math.max(0, wallet(u.id)) / 100} to refund.`); amount = -amount; }
        put('payments', { id: id('pay'), userId: u.id, amount, method: ['Cash', 'UPI', 'Bank', 'Refund'].includes(d.method) ? d.method : 'Cash', ref: text(d.ref, 'the reference', 40, false), status: 'confirmed', at: ist() });
      },
      reviewPayment(_, d) { const p = find('payments', d.id, 'Payment'); if (p.status !== 'pending') fail('This payment was already checked.'); p.status = d.ok ? 'confirmed' : 'rejected'; save('payments', p); },
      milk(u, d) {
        const on = d.date ? date(d.date) : today(), s = set(), f = i => (S.farmers.find(f => f.id === i) || {});
        return { date: on, today: today(), tank: inTank(), tankLitres: s.tankLitres, limits: { fat: s.minFat, snf: s.minSnf, temp: s.maxTemp }, chart: { baseRate: s.baseRate, baseFat: s.baseFat, baseSnf: s.baseSnf, fatStep: s.fatStep, snfStep: s.snfStep }, areas: S.areas.filter(a => a.active), mine: u.role === 'staff' ? owed(u.id) : null, collectors: u.role === 'staff' ? [] : S.users.filter(x => x.role === 'staff' && x.active).map(x => ({ id: x.id, name: x.name })),
          need: load(addDays(on, 1)).litres, milk: S.milk.filter(m => m.date === on).map(m => ({ ...m, farmer: f(m.farmerId).name, code: f(m.farmerId).code })).reverse(), dispatches: S.dispatches.filter(x => x.date === on),
          farmers: S.farmers.filter(f => f.active).map(f => ({ id: f.id, code: f.code, name: f.name, village: f.village })) };
      },
      saveFarmer(_, d) {
        const f = d.id ? find('farmers', d.id, 'Farmer') : { id: id('frm'), code: nextCode(), active: true, joined: today() };
        put('farmers', Object.assign(f, farmer(d), d.id ? { active: !!d.active } : {}));
      },
      importFarmers(_, d) {
        const rows = String(d.list || '').split(/\r?\n/).filter(l => l.trim()).map((l, i) => {
          const [name, village, ph = '', ...rest] = l.split(/[,\t]/).map(x => x.trim());
          try { return farmer({ name, village, phone: ph, payTo: rest.join(' ') }); } catch (x) { fail(`Line ${i + 1}: ${x.message} Nothing was added.`); }
        });
        if (!rows.length) fail('Paste at least one farmer.');
        if (rows.length > 1000) fail('Add up to 1,000 farmers at a time.');
        for (const r of rows) put('farmers', { id: id('frm'), code: nextCode(), active: true, joined: today(), ...r });
        return { added: rows.length };
      },
      farmers() {
        const t = {}, from = today().slice(0, 8) + '01';
        const at = i => t[i] ||= { due: 0, month: [] };
        for (const m of S.milk) if (m.accepted) { if (!m.billId) at(m.farmerId).due += m.amount; if (m.date >= from) at(m.farmerId).month.push(m); }
        for (const b of S.bills) if (b.status === 'due') at(b.farmerId).due += b.amount - b.deduction;
        const login = new Set(S.users.filter(u => u.role === 'farmer').map(u => u.farmerId));
        return { farmers: S.farmers.map(f => { const x = at(f.id); return { ...f, login: login.has(f.id), due: x.due, litres: round(x.month.reduce((a, m) => a + m.litres, 0)), paid: x.month.reduce((a, m) => a + m.amount, 0), fat: avg(x.month, 'fat'), snf: avg(x.month, 'snf') }; }).sort((a, b) => a.code - b.code) };
      },
      bills(_, d) {
        const F = new Map(S.farmers.map(f => [f.id, f])), open = S.milk.filter(m => m.accepted && !m.billId);
        return { today: today(), collectors: S.users.filter(u => u.role === 'staff').map(u => ({ id: u.id, name: u.name, phone: u.phone, ...owed(u.id) })).filter(c => c.amount), commissions: S.commissions.map(c => ({ ...c, name: (S.users.find(u => u.id === c.collectorId) || {}).name })).reverse(), unbilled: { litres: round(open.reduce((a, m) => a + m.litres, 0)), amount: open.reduce((a, m) => a + m.amount, 0), farmers: new Set(open.map(m => m.farmerId)).size, from: open.reduce((a, m) => m.date < a ? m.date : a, today()) },
          bills: S.bills.map(b => { const f = F.get(b.farmerId); return { ...b, name: f.name, code: f.code, village: f.village, phone: f.phone, payTo: f.payTo }; }).sort((a, b) => (b.status === 'due') - (a.status === 'due') || b.no - a.no).slice(0, 2000) };
      },
      makeBills(_, d) {
        const from = date(d.from, 'the first day'), to = date(d.to, 'the last day'), by = new Map();
        if (to < from) fail('The last day must be on or after the first day.');
        if (to > today()) fail('The last day cannot be in the future.');
        for (const m of S.milk) if (m.accepted && !m.billId && m.date >= from && m.date <= to) by.has(m.farmerId) ? by.get(m.farmerId).push(m) : by.set(m.farmerId, [m]);
        if (!by.size) fail('There is no unbilled milk between these days.');
        let no = S.bills.reduce((a, b) => Math.max(a, b.no), 0);
        for (const [farmerId, ms] of by) {
          const b = put('bills', { id: id('bil'), no: ++no, farmerId, from, to, litres: round(ms.reduce((a, m) => a + m.litres, 0)), fat: avg(ms, 'fat'), snf: avg(ms, 'snf'), amount: ms.reduce((a, m) => a + m.amount, 0), deduction: 0, reason: '', status: 'due', method: '', ref: '', paidOn: '' });
          for (const m of ms) { m.billId = b.id; save('milk', m); }
        }
        return { made: by.size };
      },
      payCommission(_, d) {
        const o = owed(d.id), method = ['UPI', 'Bank'].includes(d.method) ? d.method : 'Cash', ref = text(d.ref, 'the payment reference', 40, method !== 'Cash');
        if (!o.amount) fail('Nothing is owed to this collector.');
        if (Number(d.amount) !== o.amount) fail('More milk has come in since you opened this page. Refresh it and check the new amount.');
        const ms = unpaid(d.id), days = ms.map(m => m.date).sort(), c = put('commissions', { id: id('com'), collectorId: d.id, from: days[0], to: days[days.length - 1], ...o, method, ref, paidOn: today() });
        for (const m of ms) { m.commissionId = c.id; save('milk', m); }
      },
      payBill(_, d) {
        const b = find('bills', d.id, 'Bill'); if (b.status !== 'due') fail('This bill is already paid.');
        const deduction = Math.round(num(d.deduction || 0, 'the deduction', 0, b.amount / 100) * 100);
        Object.assign(b, { deduction, reason: text(d.reason, 'the reason for the deduction', 80, deduction > 0), status: 'paid', method: ['UPI', 'Bank', 'Cash'].includes(d.method) ? d.method : 'Cash', ref: text(d.ref, 'the payment reference', 40, d.method !== 'Cash'), paidOn: today() });
        save('bills', b);
      },
      addMilk(u, d) {
        const s = set(), f = S.farmers.find(f => f.code === Number(d.code)) || fail('No farmer has this number.'), on = date(d.date), accepted = d.accepted === true || d.accepted === 'true';
        if (on > today()) fail('The date cannot be in the future.');
        const shift = d.shift === 'morning' ? 'morning' : 'night';
        if (!f.active) fail('This farmer is switched off. Switch the farmer on first.');
        if (accepted && S.milk.some(m => m.farmerId === f.id && m.date === on && m.shift === shift && m.accepted)) fail(`${f.name}'s ${shift} milk is already recorded. Remove that entry first if it is wrong.`);
        const m = { litres: num(d.litres, 'litres', 0.1, 2000), fat: num(d.fat, 'the fat %', 0, 15), snf: num(d.snf, 'the SNF %', 0, 15), temp: num(d.temp, 'the temperature', 0, 50) };
        if (accepted) {
          if (!s.baseRate) fail('The milk price is not set yet. The admin sets it in Setup.');
          if (m.fat < s.minFat) fail(`Fat is below your limit of ${s.minFat}%. Reject this milk.`);
          if (m.snf < s.minSnf) fail(`SNF is below your limit of ${s.minSnf}%. Reject this milk.`);
          if (s.maxTemp && m.temp > s.maxTemp) fail(`The milk is warmer than your limit of ${s.maxTemp} °C. Reject this milk.`);
          if (inTank() + m.litres > s.tankLitres) fail(`The cooler has room for ${round(s.tankLitres - inTank())} litres only.`);
        }
        const who = u.role === 'staff' ? u.id : d.collectorId ? find('users', d.collectorId, 'Collector').id : '';
        const rate = accepted ? milkRate(m.fat, m.snf) : 0;
        put('milk', { id: id('mlk'), farmerId: f.id, date: on, shift, time: ist().slice(11, 16), ...m, accepted, rate, amount: Math.round(rate * m.litres), billId: '', collectorId: who, commission: accepted && who ? Math.round(m.litres * s.collectorRate) : 0 });
      },
      removeMilk(_, d) {
        const m = find('milk', d.id, 'Entry'); if (m.billId) fail('This milk is already on a bill, so it cannot be removed.');
        if (m.commissionId) fail('The collector has already been paid for this milk, so it cannot be removed.');
        if (m.accepted && inTank() < m.litres) fail('This milk has already left the cooler, so it cannot be removed.');
        // Kept as a voided record so the history stays complete.
        Object.assign(m, { accepted: false, voided: true, rate: 0, amount: 0, commission: 0 }); save('milk', m);
      },
      addDispatch(_, d) {
        const on = date(d.date), litres = num(d.litres, 'litres', 0.1, 2000), a = d.areaId === 'paneer' ? { name: 'Paneer making' } : find('areas', d.areaId, 'Area');
        if (on > today()) fail('The date cannot be in the future.');
        if (litres > inTank()) fail(`Only ${inTank()} litres are in the cooler.`);
        put('dispatches', { id: id('dsp'), date: on, time: /^\d\d:\d\d$/.test(d.time || '') ? d.time : ist().slice(11, 16), litres, temp: num(d.temp, 'the temperature', 0, 50), area: a.name, returned: 0 });
      },
      returnMilk(_, d) { const x = find('dispatches', d.id, 'Dispatch'); x.returned = num(d.returned, 'the litres returned', 0, x.litres); save('dispatches', x); },
      setup() { return { settings: set(), products: S.products, areas: S.areas, staff: S.users.filter(u => u.role === 'staff').map(u => ({ id: u.id, name: u.name, phone: u.phone, active: u.active })) }; },
      setStaff(_, d) { const u = find('users', d.id, 'Staff member'); if (u.role !== 'staff') fail('This is not a staff account.'); u.active = !!d.active; save('users', u); },
      saveSettings(_, d) {
        const s = set(), upi = text(d.upi, 'the UPI ID', 80, false), fssai = text(d.fssai, 'the FSSAI number', 14, false);
        if (upi && !/^[\w.-]+@[\w.-]+$/.test(upi)) fail('A UPI ID looks like name@bank.');
        if (fssai && !/^\d{14}$/.test(fssai)) fail('An FSSAI number has 14 digits.');
        Object.assign(s, { orderingOpen: !!d.orderingOpen, dailyLimit: num(d.dailyLimit, 'the daily limit', 1, 10000), paneerLimit: num(d.paneerLimit, 'the daily paneer limit', 0, 5000), tankLitres: num(d.tankLitres, 'the cooler size', 1, 20000), cutoffHour: num(d.cutoffHour, 'the deadline hour', 1, 23, true),
          slot: text(d.slot, 'the delivery time', 40, false), phone: d.phone ? phone(d.phone) : '', upi, fssai, minFat: num(d.minFat || 0, 'the lowest fat %', 0, 15), minSnf: num(d.minSnf || 0, 'the lowest SNF %', 0, 15), maxTemp: num(d.maxTemp || 0, 'the highest temperature', 0, 50),
          baseRate: paise(d.baseRate, 'the base rate', 1000), baseFat: num(d.baseFat, 'the base fat %', 0, 15), baseSnf: num(d.baseSnf, 'the base SNF %', 0, 15), fatStep: Math.round(num(d.fatStep, 'the fat step', 0, 100) * 100), snfStep: Math.round(num(d.snfStep, 'the SNF step', 0, 100) * 100), collectorRate: Math.round(num(d.collectorRate || 0, 'the collector commission', 0, 100) * 100),
          milkNote: text(d.milkNote, 'the milk safety note', 160) });
        save('settings', s);
      },
      saveProduct(_, d) {
        const p = d.id ? find('products', d.id, 'Pack') : { id: id('prd') };
        put('products', Object.assign(p, { name: text(d.name, 'the pack name', 60), kind: d.kind === 'paneer' ? 'paneer' : 'milk', size: num(d.size, 'the pack size', 0.05, 50), price: paise(d.price, 'the price', 10000), active: !!d.active }));
      },
      saveArea(_, d) { const a = d.id ? find('areas', d.id, 'Area') : { id: id('area') }; put('areas', Object.assign(a, { name: text(d.name, 'the area name', 60), stop: text(d.stop, 'the milk ATM stop', 100, false), time: text(d.time, 'the stop time', 40, false), active: !!d.active })); }
    };

    function addUser(d, role = 'customer') {
      const ph = phone(d.phone);
      if (S.users.some(u => u.phone === ph)) fail('This mobile number already has an account. Sign in instead.');
      const info = role === 'admin' || role === 'staff' ? { name: text(d.name, 'a name', 80) } : role === 'farmer' ? { name: d.name, farmerId: d.farmerId } : profile(d);
      return put('users', { id: id('usr'), role, phone: ph, active: true, skips: [], pause: null, joined: today(), ...info });
    }
    function run(user, action, data = {}) {
      closeDays();
      const own = (o, k) => Object.prototype.hasOwnProperty.call(o, k);
      if (typeof data !== 'object' || !data) data = {};
      if (own(pub, action)) return pub[action](user);
      if (!user) fail('Sign in first.');
      if (user.role === 'customer' && !user.active) fail('This account is switched off. Call us for help.');
      if (user.role === 'customer' && own(customer, action)) return customer[action](user, data);
      if (user.role === 'farmer' && own(farmerSide, action)) return farmerSide[action](user);
      if (user.role === 'staff' && ['milk', 'addMilk', 'removeMilk', 'addDispatch', 'returnMilk'].includes(action)) return admin[action](user, data);
      if (user.role === 'admin' && own(admin, action)) return admin[action](user, data);
      fail('You cannot do that from this account.');
    }
    return { run, addUser, phone, state: S, today, lock, wallet, inTank };
  }
  const api = { create, UserError, COLLECTIONS, addDays };
  if (typeof module !== 'undefined') module.exports = api; else root.DairyCore = api;
})(typeof globalThis !== 'undefined' ? globalThis : this);
