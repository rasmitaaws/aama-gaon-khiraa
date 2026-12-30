/* Made-up records for the demo only. The real site never loads this file. */
window.demoData = function (Core) {
  const S = {}, H = 36e5, now = Date.now(); let t = now - 6 * 24 * H;
  const c = Core.create(S, () => {}, () => t), day = 24 * H;
  const dayNo = () => Math.floor(t / day);
  const run = (u, a, d) => c.run(u, a, d);
  const boss = c.addUser({ name: 'Dairy admin', phone: '9000000001' }, 'admin');
  run(boss, 'saveSettings', { orderingOpen: true, dailyLimit: 200, paneerLimit: 15, tankLitres: 1000, cutoffHour: 18, slot: '6 to 8 am', phone: '9000000000', upi: 'sample@upi', fssai: '', minFat: 3.2, minSnf: 8.3, maxTemp: 0, baseRate: 40, collectorRate: 2, baseFat: 4, baseSnf: 8.5, fatStep: 0.5, snfStep: 0.25, milkNote: 'This is chilled raw milk. Boil it before drinking.' });
  const centre = c.addUser({ name: 'Centre person', phone: '9000000301' }, 'staff');
  S.areas.length = 0;
  [['Patia', 'Park main gate', '6.00 to 6.40 am'], ['Khandagiri', 'Market square', '7.00 to 7.30 am'], ['Old Town', 'Lake road corner', '7.45 to 8.15 am'], ['Rasulgarh', 'Canteen block', '8.30 to 9.00 am'], ['Trident Galaxy 1', 'At the society', ''], ['Trident Galaxy 2', 'At the society', ''], ['Trident Galaxy 3', 'At the society', '']].forEach(([name, stop, time]) => run(boss, 'saveArea', { name, stop, time, active: true }));
  [['paneer-200', 90], ['paneer-500', 220]].forEach(([id, price]) => run(boss, 'saveProduct', { ...S.products.find(p => p.id === id), price, active: true }));
  const ar = S.areas.map(a => a.id), first = () => Core.addDays(c.lock(), 1);
  const people = [
    ['Anita Mohanty', 'home', 0, 'B-204, Lotus Block', 'Near the park gate', 'milk-1000', 2, 'daily'],
    ['Bikash Sahoo', 'home', 0, 'B-310, Lotus Block', '', 'milk-500', 1, 'daily'],
    ['Lotus Block residents', 'society', 0, 'Society office, Lotus Block', 'Main gate', 'milk-1000', 28, 'daily'],
    ['Priya Das', 'home', 1, 'Plot 41, Lane 3', 'Opposite the school', 'milk-500', 3, 'alternate'],
    ['Maa Tea Stall', 'shop', 1, 'Shop 6, market road', '', 'milk-1000', 18, 'daily'],
    ['Soumya Panda', 'home', 1, 'Plot 77, Lane 5', '', 'milk-1000', 1, 'days', [1, 3, 5]],
    ['Gitanjali Nayak', 'home', 2, 'House 12, temple lane', 'Blue gate', 'milk-1000', 2, 'daily'],
    ['Sweet House', 'shop', 2, 'Shop 2, main road', '', 'milk-1000', 30, 'daily'],
    ['Rakesh Behera', 'home', 3, 'Quarter 9', '', 'milk-500', 2, 'daily'],
    ['Station Canteen', 'shop', 3, 'Ground floor, canteen block', '', 'milk-1000', 22, 'daily']];
  const cs = people.map((p, i) => {
    const u = c.addUser({ name: p[0], phone: '90000001' + String(i).padStart(2, '0'), type: p[1], areaId: ar[p[2]], address: p[3], landmark: p[4] });
    if (i === 1 || i === 5) run(u, 'saveProfile', { ...u, mode: 'atm' });
    run(u, 'saveSub', { productId: p[5], qty: p[6], pattern: p[7], days: p[8], start: first() });
    if (i === 0 || i === 7) run(u, 'saveSub', { productId: i ? 'paneer-500' : 'paneer-200', qty: i ? 10 : 1, pattern: i ? 'daily' : 'days', days: [0, 3, 6], start: first() });
    run(boss, 'addPayment', { userId: u.id, amount: [2000, 500, 20000, 1000, 9000, 60, 1500, 32000, 600, 12000][i], method: i % 2 ? 'Cash' : 'UPI' }); return u;
  });
  const fm = Array.from({ length: 24 }, (_, i) => [['Hari', 'Kuni', 'Madhab', 'Sabitri', 'Gobinda', 'Laxmi'][i % 6] + ' ' + ['Swain', 'Pradhan', 'Barik', 'Rout'][Math.floor(i / 6)], ['Village A', 'Gop', 'Village A', 'Village B'][i % 4]]);
  fm.forEach(f => run(boss, 'saveFarmer', { name: f[0], village: f[1] })); const farmers = S.farmers.map(f => f.code);
  c.addUser({ name: S.farmers[0].name, phone: '9000000201', farmerId: S.farmers[0].id }, 'farmer');
  while (t + day <= now + 1) {
    t += day; run(null, 'home'); const d = c.today();
    farmers.forEach((f, i) => run(centre, 'addMilk', { code: f, date: d, shift: 'night', litres: 5 + i % 7 + (dayNo() + i) % 3, fat: +(3.6 + ((i * 3 + dayNo()) % 12) / 10).toFixed(1), snf: +(8.3 + (i % 5) / 10).toFixed(1), temp: 31, accepted: true }));
    const os = S.orders.filter(o => o.date === d && o.status !== 'held'), last = t + day > now + 1;
    ar.forEach(a => { const L = os.filter(o => S.users.find(u => u.id === o.userId).areaId === a).reduce((s, o) => s + o.litres, 0); if (L && (!last || a === ar[0])) run(boss, 'addDispatch', { date: d, time: '05:15', litres: L, temp: 4, areaId: a }); });
    run(boss, 'addDispatch', { date: d, time: '21:30', litres: last ? 30 : c.inTank(), temp: 4, areaId: 'paneer' });
    const done = last ? os.filter(o => S.users.find(u => u.id === o.userId).areaId === ar[0]) : os;
    if (done.length) run(boss, 'mark', { ids: done.map(o => o.id), status: 'delivered' });
  }
  run(centre, 'addMilk', { code: farmers[2], shift: 'morning', date: c.today(), litres: 9, fat: 2.6, snf: 7.4, temp: 33, accepted: false });
  run(boss, 'makeBills', { from: Core.addDays(c.today(), -7), to: Core.addDays(c.today(), -2) });
  S.bills.slice(0, 6).forEach((b, i) => run(boss, 'payBill', { id: b.id, method: 'UPI', ref: 'SAMPLE-F' + (i + 1), deduction: i ? 0 : 100, reason: i ? '' : 'Advance taken' }));
  run(cs[7], 'reportPayment', { amount: 9000, ref: 'SAMPLE-4471' });
  run(cs[4], 'reportPayment', { amount: 3500, ref: 'SAMPLE-4480' });
  run(cs[0], 'placeOrder', { productId: 'milk-500', qty: 4, date: Core.addDays(first(), 3) });
  return S;
};
