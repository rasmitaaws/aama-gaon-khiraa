package com.freshmilk.dairy;

import static com.freshmilk.dairy.In.*;
import java.math.*;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.*;

/** What the dairy admin can do. */
class Admin {
    static final String OWED = "accepted AND collector_id = ? AND commission > 0 AND commission_id IS NULL";
    private final Dairy d; private final Db.Tx tx; private final long me; private final boolean staff;
    Admin(Dairy d, Map<String, Object> user) { this.d = d; this.tx = d.tx; me = (Long) user.get("id"); staff = "staff".equals(user.get("role")); }

    Object run(String action, In in) throws SQLException {
        switch (action) {
            case "day": return day(in);
            case "mark": mark(in); break;
            case "customers": return customers();
            case "setCustomer": setCustomer(in); break;
            case "payments": return payments();
            case "addPayment": addPayment(in); break;
            case "reviewPayment":
                if (tx.run("UPDATE payments SET status = ? WHERE id = ? AND status = 'pending'", in.yes("ok") ? "confirmed" : "rejected", in.id("id", "Payment")) == 0) throw fail("This payment was already checked."); break;
            case "milk": return milk(in);
            case "addMilk": addMilk(in); break;
            case "removeMilk": removeMilk(in); break;
            case "addDispatch": addDispatch(in); break;
            case "returnMilk": returnMilk(in); break;
            case "farmers": return farmers();
            case "saveFarmer": saveFarmer(in); break;
            case "importFarmers": return importFarmers(in);
            case "bills": return bills();
            case "makeBills": return makeBills(in);
            case "payBill": payBill(in); break;
            case "payCommission": payCommission(in); break;
            case "setup": return Map.of("settings", d.set, "products", tx.list("SELECT id, name, kind, size, price, active FROM products ORDER BY id"), "areas", tx.list("SELECT id, name, stop, stop_time \"time\", active FROM areas ORDER BY id"),
                "staff", tx.list("SELECT id, name, phone, active FROM users WHERE role = 'staff' ORDER BY name"));
            case "setStaff": {
                long id = in.id("id", "Staff member");
                if (tx.run("UPDATE users SET active = ? WHERE id = ? AND role = 'staff'", in.yes("active"), id) == 0) throw gone("Staff member");
                tx.run("DELETE FROM sessions WHERE user_id = ?", id); break;
            }
            case "saveSettings": saveSettings(in); break;
            case "saveProduct": saveProduct(in); break;
            case "saveArea": saveArea(in); break;
            default: throw fail("You cannot do that from this account.");
        }
        return Map.of();
    }

    /* ---------- deliveries ---------- */
    private Object day(In in) throws SQLException {
        LocalDate on = in.has("date") ? in.date("date", "a date") : d.today; String day = on.toString(); boolean locked = !on.isAfter(d.lock);
        String who = "json_build_object('id', u.id, 'name', u.name, 'phone', u.phone, 'address', u.address, 'landmark', u.landmark, 'mode', u.mode, 'area', COALESCE(a.name, 'No area')) customer";
        var orders = new ArrayList<>(tx.list("SELECT o.id, o.day date, o.kind, o.status, o.litres, o.kg, o.amount, " + Dairy.ITEMS + ", " + who + " FROM orders o JOIN users u ON u.id = o.user_id LEFT JOIN areas a ON a.id = u.area_id WHERE o.day = ?::date AND o.status <> 'cancelled' ORDER BY u.name, o.id", day));
        if (!locked) orders.addAll(tx.list("SELECT 'plan-' || u.id id, 'plan' kind, 'planned' status, t.litres, t.kg, t.amount, t.items, " + who + " FROM (SELECT user_id, " + Dairy.PLAN_ITEMS + " FROM plan_lines(?::date, ?::date) WHERE NOT away GROUP BY user_id) t JOIN users u ON u.id = t.user_id LEFT JOIN areas a ON a.id = u.area_id ORDER BY u.name", day, day));
        var out = new LinkedHashMap<String, Object>();
        out.put("date", day); out.put("today", d.today.toString()); out.put("locked", locked); out.put("orders", orders);
        out.put("limit", d.set.get("dailyLimit")); out.put("paneerLimit", d.set.get("paneerLimit")); out.put("cutoffHour", d.set.get("cutoffHour")); out.put("tank", d.inTank());
        out.put("week", tx.list("SELECT g.d::date date, COALESCE(l.litres, 0) litres, COALESCE(l.kg, 0) kg FROM generate_series(?::timestamp, ?::timestamp, interval '1 day') g(d) LEFT JOIN day_loads(?::date, ?::date, ?::date) l ON l.day = g.d::date ORDER BY 1", d.today.toString(), d.today.plusDays(6).toString(), d.today.toString(), d.today.plusDays(6).toString(), d.lock.toString()));
        out.put("pendingPayments", tx.number("SELECT count(*) FROM payments WHERE status = 'pending'"));
        var todo = new ArrayList<String>();
        if (!Dairy.b(d.set, "orderingOpen")) todo.add("Open ordering when you are ready to deliver");
        if (Dairy.i(d.set, "baseRate") == 0) todo.add("Set the milk price for farmers and the collector commission");
        if (d.set.get("phone").equals("")) todo.add("Add the phone number customers should call");
        if (d.set.get("upi").equals("")) todo.add("Add your UPI ID");
        if (d.set.get("fssai").equals("")) todo.add("Add your FSSAI licence or registration number");
        out.put("todo", todo);
        return out;
    }
    private void mark(In in) throws SQLException {
        String status = in.str("status");
        if (!List.of("scheduled", "delivered", "missed").contains(status)) throw fail("Choose delivered or missed.");
        var spend = new HashSet<Long>();
        for (Object x : in.many("ids")) {
            long id = id(x, "Order"); var o = tx.one("SELECT user_id, status, day FROM orders WHERE id = ?", id);
            if (o == null) throw gone("Order");
            if (o.get("status").equals("cancelled")) throw fail("This order was cancelled.");
            if (LocalDate.parse((String) o.get("day")).isAfter(d.today) && !status.equals("scheduled")) throw fail("You can mark a delivery only on its day or later.");
            if (List.of("held", "missed").contains(o.get("status")) && !status.equals("missed")) spend.add((Long) o.get("user_id"));
            tx.run("UPDATE orders SET status = ? WHERE id = ?", status, id);
        }
        for (long u : spend) if (d.wallet(u) < 0) throw fail(tx.value("SELECT name FROM users WHERE id = ?", u) + " does not have enough money in the wallet for this.");
    }

    /* ---------- customers and wallets ---------- */
    private Object customers() throws SQLException {
        return Map.of("customers", tx.list("""
            SELECT u.id, u.name, u.phone, u.type, u.address, u.landmark, u.mode, u.active, COALESCE(a.name, 'No area') area, wallet(u.id) wallet, CASE WHEN u.pause_from IS NOT NULL THEN json_build_object('from', u.pause_from, 'to', u.pause_to) END pause,
              COALESCE((SELECT json_agg(json_build_object('id', s.id, 'name', p.name, 'qty', s.qty, 'pattern', s.pattern, 'days', s.days) ORDER BY s.id) FROM subs s JOIN products p ON p.id = s.product_id WHERE s.user_id = u.id AND s.active), '[]') plans
            FROM users u LEFT JOIN areas a ON a.id = u.area_id WHERE u.role = 'customer' ORDER BY u.name"""));
    }
    private void setCustomer(In in) throws SQLException {
        long id = in.id("id", "Customer"); boolean on = in.yes("active");
        d.withinLimit(() -> { if (tx.run("UPDATE users SET active = ? WHERE id = ? AND role = 'customer'", on, id) == 0) throw gone("Customer"); });
        if (!on) tx.run("DELETE FROM sessions WHERE user_id = ?", id);
    }
    private Object payments() throws SQLException {
        return Map.of("payments", tx.list("SELECT p.id, u.name, p.amount, p.method, p.ref, p.status, to_char(p.at AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI') at FROM payments p JOIN users u ON u.id = p.user_id ORDER BY p.status = 'pending' DESC, p.id DESC LIMIT 300"),
            "customers", tx.list("SELECT id, name, phone, wallet(id) wallet FROM users WHERE role = 'customer' ORDER BY name"));
    }
    private void addPayment(In in) throws SQLException {
        if (!in.has("userId")) throw fail("Choose a customer.");
        long id = in.id("userId", "Customer");
        if (tx.one("SELECT id FROM users WHERE id = ? AND role = 'customer'", id) == null) throw gone("Customer");
        int amount = in.paise("amount", "the amount", 0.01, 1000000); String method = in.pick("method", "Cash", "UPI", "Bank", "Refund"), ref = in.text("ref", "the reference", 40, false);
        if (method.equals("Refund")) { long w = d.wallet(id); if (amount > w) throw fail("The wallet has only " + rupees(w) + " to refund."); amount = -amount; }
        if (method.equals("UPI") && !ref.isEmpty() && tx.one("SELECT id FROM payments WHERE lower(ref) = lower(?) AND method = 'UPI' AND status <> 'rejected'", ref) != null) throw fail("This UPI reference is already recorded.");
        tx.run("INSERT INTO payments (user_id, amount, method, ref, status, at) VALUES (?, ?, ?, ?, 'confirmed', ?::timestamptz)", id, amount, method, ref, d.clock.instant().toString());
    }

    /* ---------- milk collection ---------- */
    private Object milk(In in) throws SQLException {
        LocalDate on = in.has("date") ? in.date("date", "a date") : d.today; String day = on.toString();
        var need = tx.one("SELECT litres FROM day_loads(?::date, ?::date, ?::date)", on.plusDays(1).toString(), on.plusDays(1).toString(), d.lock.toString());
        var out = new LinkedHashMap<String, Object>();
        out.put("date", day); out.put("today", d.today.toString()); out.put("tank", d.inTank()); out.put("tankLitres", d.set.get("tankLitres"));
        out.put("limits", Map.of("fat", d.set.get("minFat"), "snf", d.set.get("minSnf"), "temp", d.set.get("maxTemp"))); out.put("chart", tx.one(Dairy.CHART));
        out.put("areas", tx.list("SELECT id, name FROM areas WHERE active ORDER BY id")); out.put("need", need == null ? 0 : need.get("litres"));
        out.put("milk", tx.list("SELECT m.id, m.shift, m.at_time \"time\", m.litres, m.fat, m.snf, m.temp, m.accepted, m.voided, m.rate, m.amount, m.bill_id \"billId\", f.name farmer, f.id code FROM milk m JOIN farmers f ON f.id = m.farmer_id WHERE m.day = ?::date ORDER BY m.id DESC", day));
        out.put("dispatches", tx.list("SELECT id, area, litres, returned, temp, at_time \"time\" FROM dispatches WHERE day = ?::date ORDER BY id", day));
        out.put("farmers", tx.list("SELECT id, id code, name, village FROM farmers WHERE active ORDER BY id"));
        // A collector sees only their own commission. The admin chooses who collected the milk.
        out.put("mine", staff ? tx.one("SELECT COALESCE(sum(litres), 0) litres, COALESCE(sum(commission), 0) amount FROM milk WHERE " + OWED, me) : null);
        out.put("collectors", staff ? List.of() : tx.list("SELECT id, name FROM users WHERE role = 'staff' AND active ORDER BY name"));
        return out;
    }
    private LocalDate past(In in) { LocalDate x = in.date("date", "a date"); if (x.isAfter(d.today)) throw fail("The date cannot be in the future."); return x; }
    private void addMilk(In in) throws SQLException {
        var f = in.has("code") ? tx.one("SELECT id, name, active FROM farmers WHERE id = ?::int", String.valueOf(Math.min(in.id("code", "Farmer"), 999999))) : null;
        if (f == null) throw fail("No farmer has this number.");
        if (!Dairy.b(f, "active")) throw fail("This farmer is switched off. Switch the farmer on first.");
        LocalDate on = past(in); String shift = in.pick("shift", "night", "morning"); boolean ok = in.yes("accepted");
        BigDecimal litres = in.num("litres", "litres", 0.1, 2000).setScale(2, RoundingMode.HALF_UP), fat = in.num("fat", "the fat %", 0, 15).setScale(2, RoundingMode.HALF_UP), snf = in.num("snf", "the SNF %", 0, 15).setScale(2, RoundingMode.HALF_UP), temp = in.num("temp", "the temperature", 0, 50);
        if (ok) {
            if (Dairy.i(d.set, "baseRate") == 0) throw fail("The milk price is not set yet. The admin sets it in Setup.");
            if (tx.one("SELECT id FROM milk WHERE farmer_id = ? AND day = ?::date AND shift = ? AND accepted", f.get("id"), on.toString(), shift) != null) throw fail(f.get("name") + "'s " + shift + " milk is already recorded. Remove that entry first if it is wrong.");
            BigDecimal minFat = Dairy.n(d.set, "minFat"), minSnf = Dairy.n(d.set, "minSnf"), maxTemp = Dairy.n(d.set, "maxTemp"), room = Dairy.n(d.set, "tankLitres").subtract(d.inTank());
            if (fat.compareTo(minFat) < 0) throw fail("Fat is below your limit of " + plain(minFat) + "%. Reject this milk.");
            if (snf.compareTo(minSnf) < 0) throw fail("SNF is below your limit of " + plain(minSnf) + "%. Reject this milk.");
            if (maxTemp.signum() > 0 && temp.compareTo(maxTemp) > 0) throw fail("The milk is warmer than your limit of " + plain(maxTemp) + " °C. Reject this milk.");
            if (litres.compareTo(room) > 0) throw fail("The cooler has room for " + plain(room.max(BigDecimal.ZERO)) + " litres only.");
        }
        int rate = ok ? d.milkRate(fat, snf) : 0, amount = litres.multiply(BigDecimal.valueOf(rate)).setScale(0, RoundingMode.HALF_UP).intValue();
        Long collector = staff ? (Long) me : in.has("collectorId") ? (Long) in.id("collectorId", "Collector") : null;
        if (collector != null && tx.one("SELECT id FROM users WHERE id = ? AND role = 'staff'", collector) == null) throw gone("Collector");
        int commission = ok && collector != null ? litres.multiply(Dairy.n(d.set, "collectorRate")).setScale(0, RoundingMode.HALF_UP).intValue() : 0;
        tx.run("INSERT INTO milk (farmer_id, day, shift, at_time, litres, fat, snf, temp, accepted, rate, amount, collector_id, commission) VALUES (?, ?::date, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::bigint, ?)", f.get("id"), on.toString(), shift, d.time(), litres, fat, snf, temp, ok, rate, amount, collector == null ? null : collector.toString(), commission);
    }
    private void removeMilk(In in) throws SQLException {
        long id = in.id("id", "Entry"); var m = tx.one("SELECT litres, accepted, bill_id, commission_id FROM milk WHERE id = ?", id);
        if (m == null) throw gone("Entry");
        if (m.get("bill_id") != null) throw fail("This milk is already on a bill, so it cannot be removed.");
        if (m.get("commission_id") != null) throw fail("The collector has already been paid for this milk, so it cannot be removed.");
        if (Dairy.b(m, "accepted") && d.inTank().compareTo(Dairy.n(m, "litres")) < 0) throw fail("This milk has already left the cooler, so it cannot be removed.");
        tx.run("UPDATE milk SET accepted = false, voided = true, rate = 0, amount = 0, commission = 0 WHERE id = ?", id);   // kept, so the history stays complete
    }
    private void addDispatch(In in) throws SQLException {
        LocalDate on = past(in); BigDecimal litres = in.num("litres", "litres", 0.1, 2000), tank = d.inTank();
        Object area = in.str("areaId").equals("paneer") ? "Paneer making" : tx.value("SELECT name FROM areas WHERE id = ?", in.id("areaId", "Area"));
        if (area == null) throw gone("Area");
        if (litres.compareTo(tank) > 0) throw fail("Only " + plain(tank) + " litres are in the cooler.");
        String t = in.str("time").matches("\\d\\d:\\d\\d") ? in.str("time") : d.time();
        tx.run("INSERT INTO dispatches (day, at_time, area, litres, temp) VALUES (?::date, ?, ?, ?, ?)", on.toString(), t, area, litres, in.num("temp", "the temperature", 0, 50));
    }
    private void returnMilk(In in) throws SQLException {
        long id = in.id("id", "Dispatch"); var x = tx.one("SELECT litres FROM dispatches WHERE id = ?", id);
        if (x == null) throw gone("Dispatch");
        tx.run("UPDATE dispatches SET returned = ? WHERE id = ?", in.num("returned", "the litres returned", 0, Dairy.n(x, "litres").doubleValue()), id);
        if (d.inTank().signum() < 0) throw fail("That milk has already been used again, so the return cannot be lowered.");
    }

    /* ---------- farmers and bills ---------- */
    private Object farmers() throws SQLException {
        return Map.of("farmers", tx.list("""
            SELECT f.id, f.id code, f.name, f.village, f.phone, f.pay_to "payTo", f.active, EXISTS (SELECT 1 FROM users u WHERE u.farmer_id = f.id) login,
              COALESCE(m.litres, 0) litres, COALESCE(m.fat, 0) fat, COALESCE(m.snf, 0) snf, COALESCE(m.paid, 0) paid, COALESCE(n.due, 0) + COALESCE(b.due, 0) due
            FROM farmers f
            LEFT JOIN (SELECT farmer_id, sum(litres) litres, sum(amount) paid, round(sum(fat * litres) / sum(litres), 2) fat, round(sum(snf * litres) / sum(litres), 2) snf FROM milk WHERE accepted AND day >= ?::date GROUP BY farmer_id) m ON m.farmer_id = f.id
            LEFT JOIN (SELECT farmer_id, sum(amount) due FROM milk WHERE accepted AND bill_id IS NULL GROUP BY farmer_id) n ON n.farmer_id = f.id
            LEFT JOIN (SELECT farmer_id, sum(amount) due FROM bills WHERE status = 'due' GROUP BY farmer_id) b ON b.farmer_id = f.id ORDER BY f.id""", d.today.withDayOfMonth(1).toString()));
    }
    private Object[] farmer(In in) { return new Object[] {in.text("name", "the farmer's name", 80), in.text("village", "the village", 80), in.has("phone") ? phone(in.str("phone")) : "", in.text("payTo", "the UPI ID or bank details", 120, false)}; }
    private void insertFarmer(Object[] f) throws SQLException { tx.run("INSERT INTO farmers (id, name, village, phone, pay_to, joined) SELECT COALESCE(max(id), 0) + 1, ?, ?, ?, ?, ?::date FROM farmers", f[0], f[1], f[2], f[3], d.today.toString()); }
    private void saveFarmer(In in) throws SQLException {
        Object[] f = farmer(in);
        if (!in.has("id")) insertFarmer(f);
        else if (tx.run("UPDATE farmers SET name = ?, village = ?, phone = ?, pay_to = ?, active = ? WHERE id = ?", f[0], f[1], f[2], f[3], in.yes("active"), in.id("id", "Farmer")) == 0) throw gone("Farmer");
    }
    private Object importFarmers(In in) throws SQLException {
        String[] lines = in.str("list").lines().filter(l -> !l.isBlank()).toArray(String[]::new);
        if (lines.length == 0) throw fail("Paste at least one farmer.");
        if (lines.length > 1000) throw fail("Add up to 1,000 farmers at a time.");
        for (int i = 0; i < lines.length; i++) {
            String[] c = lines[i].split("[,\\t]", 4);
            try { insertFarmer(farmer(new In(Map.of("name", c[0], "village", c.length > 1 ? c[1] : "", "phone", c.length > 2 ? c[2] : "", "payTo", c.length > 3 ? c[3] : "")))); }
            catch (UserError e) { throw fail("Line " + (i + 1) + ": " + e.getMessage() + " Nothing was added."); }
        }
        return Map.of("added", lines.length);
    }
    private Object bills() throws SQLException {
        return Map.of("today", d.today.toString(),
            "unbilled", tx.one("SELECT COALESCE(sum(litres), 0) litres, COALESCE(sum(amount), 0) amount, count(DISTINCT farmer_id) farmers, COALESCE(min(day), ?::date) \"from\" FROM milk WHERE accepted AND bill_id IS NULL", d.today.toString()),
            "collectors", tx.list("SELECT u.id, u.name, u.phone, sum(m.litres) litres, sum(m.commission) amount FROM milk m JOIN users u ON u.id = m.collector_id WHERE m.accepted AND m.commission > 0 AND m.commission_id IS NULL GROUP BY u.id ORDER BY u.name"),
            "commissions", tx.list("SELECT c.id, u.name, c.from_day \"from\", c.to_day \"to\", c.litres, c.amount, c.method, c.ref, c.paid_on \"paidOn\" FROM commissions c JOIN users u ON u.id = c.collector_id ORDER BY c.id DESC LIMIT 100"),
            "bills", tx.list("SELECT b.id, b.id no, b.from_day \"from\", b.to_day \"to\", b.litres, b.fat, b.snf, b.amount, b.deduction, b.reason, b.status, b.method, b.ref, b.paid_on \"paidOn\", f.name, f.id code, f.village, f.phone, f.pay_to \"payTo\" FROM bills b JOIN farmers f ON f.id = b.farmer_id ORDER BY b.status = 'due' DESC, b.id DESC LIMIT 2000"));
    }
    private Object makeBills(In in) throws SQLException {
        LocalDate from = in.date("from", "the first day"), to = in.date("to", "the last day");
        if (to.isBefore(from)) throw fail("The last day must be on or after the first day.");
        if (to.isAfter(d.today)) throw fail("The last day cannot be in the future.");
        int last = (int) tx.number("SELECT COALESCE(max(id), 0) FROM bills"); String a = from.toString(), b = to.toString();
        int made = tx.run("INSERT INTO bills (id, farmer_id, from_day, to_day, litres, fat, snf, amount) SELECT ?::int + row_number() OVER (ORDER BY farmer_id), farmer_id, ?::date, ?::date, sum(litres), round(sum(fat * litres) / sum(litres), 2), round(sum(snf * litres) / sum(litres), 2), sum(amount) FROM milk WHERE accepted AND bill_id IS NULL AND day BETWEEN ?::date AND ?::date GROUP BY farmer_id", last, a, b, a, b);
        if (made == 0) throw fail("There is no unbilled milk between these days.");
        tx.run("UPDATE milk m SET bill_id = b.id FROM bills b WHERE b.id > ? AND b.farmer_id = m.farmer_id AND m.accepted AND m.bill_id IS NULL AND m.day BETWEEN ?::date AND ?::date", last, a, b);
        return Map.of("made", made);
    }
    private void payBill(In in) throws SQLException {
        long id = in.id("id", "Bill"); var b = tx.one("SELECT amount, status FROM bills WHERE id = ?", id);
        if (b == null) throw gone("Bill");
        if (!b.get("status").equals("due")) throw fail("This bill is already paid.");
        int cut = in.paise("deduction", "the deduction", 0, Dairy.i(b, "amount") / 100.0); String method = in.pick("method", "Cash", "UPI", "Bank");
        tx.run("UPDATE bills SET deduction = ?, reason = ?, status = 'paid', method = ?, ref = ?, paid_on = ?::date WHERE id = ?", cut, in.text("reason", "the reason for the deduction", 80, cut > 0), method, in.text("ref", "the payment reference", 40, !method.equals("Cash")), d.today.toString(), id);
    }

    /** Pays a collector for all milk not yet paid for. Only records it; the admin sends the money. */
    private void payCommission(In in) throws SQLException {
        long id = in.id("id", "Collector"); String method = in.pick("method", "Cash", "UPI", "Bank"), ref = in.text("ref", "the payment reference", 40, !method.equals("Cash"));
        if (((Number) in.num("amount", "the amount", 0, 10_000_000)).intValue() != tx.number("SELECT COALESCE(sum(commission), 0) FROM milk WHERE " + OWED, id)) throw fail("More milk has come in since you opened this page. Refresh it and check the new amount.");
        if (tx.run("INSERT INTO commissions (collector_id, from_day, to_day, litres, amount, method, ref, paid_on) SELECT collector_id, min(day), max(day), sum(litres), sum(commission), ?, ?, ?::date FROM milk WHERE " + OWED + " GROUP BY collector_id", method, ref, d.today.toString(), id) == 0) throw fail("Nothing is owed to this collector.");
        tx.run("UPDATE milk SET commission_id = (SELECT max(id) FROM commissions) WHERE " + OWED, id);
    }

    /* ---------- setup ---------- */
    private void saveSettings(In in) throws SQLException {
        String upi = in.text("upi", "the UPI ID", 80, false), fssai = in.text("fssai", "the FSSAI number", 14, false);
        if (!upi.isEmpty() && !upi.matches("[\\w.-]+@[\\w.-]+")) throw fail("A UPI ID looks like name@bank.");
        if (!fssai.isEmpty() && !fssai.matches("\\d{14}")) throw fail("An FSSAI number has 14 digits.");
        tx.run("UPDATE settings SET ordering_open = ?, daily_limit = ?, paneer_limit = ?, tank_litres = ?, cutoff_hour = ?, slot = ?, phone = ?, upi = ?, fssai = ?, min_fat = ?, min_snf = ?, max_temp = ?, base_rate = ?, base_fat = ?, base_snf = ?, fat_step = ?, snf_step = ?, collector_rate = ?, milk_note = ?",
            in.yes("orderingOpen"), in.num("dailyLimit", "the daily limit", 1, 10000), in.num("paneerLimit", "the daily paneer limit", 0, 5000), in.num("tankLitres", "the cooler size", 1, 20000), in.whole("cutoffHour", "the deadline hour", 1, 23),
            in.text("slot", "the delivery time", 40, false), in.has("phone") ? phone(in.str("phone")) : "", upi, fssai, in.numOr0("minFat", "the lowest fat %", 0, 15), in.numOr0("minSnf", "the lowest SNF %", 0, 15), in.numOr0("maxTemp", "the highest temperature", 0, 50),
            in.paise("baseRate", "the base rate", 0.01, 1000), in.num("baseFat", "the base fat %", 0, 15), in.num("baseSnf", "the base SNF %", 0, 15), in.paise("fatStep", "the fat step", 0, 100), in.paise("snfStep", "the SNF step", 0, 100), in.paise("collectorRate", "the collector commission", 0, 100), in.text("milkNote", "the milk safety note", 160));
    }
    private void saveProduct(In in) throws SQLException {
        Object[] p = {in.text("name", "the product name", 60), in.pick("kind", "milk", "paneer"), in.num("size", "the pack size", 0.05, 50), in.paise("price", "the price", 0.01, 10000), in.yes("active")};
        if (!in.has("id")) tx.run("INSERT INTO products (name, kind, size, price, active) VALUES (?, ?, ?, ?, ?)", p);
        else if (tx.run("UPDATE products SET name = ?, kind = ?, size = ?, price = ?, active = ? WHERE id = ?", p[0], p[1], p[2], p[3], p[4], in.id("id", "Product")) == 0) throw gone("Product");
    }
    private void saveArea(In in) throws SQLException {
        Object[] a = {in.text("name", "the area name", 60), in.text("stop", "the milk ATM stop", 100, false), in.text("time", "the stop time", 40, false), in.yes("active")};
        if (!in.has("id")) tx.run("INSERT INTO areas (name, stop, stop_time, active) VALUES (?, ?, ?, ?)", a);
        else if (tx.run("UPDATE areas SET name = ?, stop = ?, stop_time = ?, active = ? WHERE id = ?", a[0], a[1], a[2], a[3], in.id("id", "Area")) == 0) throw gone("Area");
    }
}
