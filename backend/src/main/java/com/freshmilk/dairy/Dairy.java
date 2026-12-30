package com.freshmilk.dairy;

import static com.freshmilk.dairy.In.*;
import java.math.*;
import java.sql.SQLException;
import java.time.*;
import java.util.*;

/** Rules shared by every kind of user, for one request. */
public class Dairy {
    static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    static final String ITEMS = "(SELECT json_agg(json_build_object('productId', i.product_id, 'name', i.name, 'kind', i.kind, 'size', i.size, 'qty', i.qty, 'price', i.price)) FROM order_items i WHERE i.order_id = o.id) items";
    static final String PLAN_ITEMS = "json_agg(json_build_object('productId', product_id, 'name', name, 'kind', kind, 'size', size, 'qty', qty, 'price', price)) items, COALESCE(sum(size * qty) FILTER (WHERE kind = 'milk'), 0) litres, COALESCE(sum(size * qty) FILTER (WHERE kind = 'paneer'), 0) kg, sum(qty * price) amount";
    static final String CHART = "SELECT base_rate \"baseRate\", base_fat \"baseFat\", base_snf \"baseSnf\", fat_step \"fatStep\", snf_step \"snfStep\" FROM settings";

    final Db.Tx tx; final Clock clock; final Map<String, Object> set; final LocalDate today, lock;

    Dairy(Db.Tx tx, Clock clock) throws SQLException {
        this.tx = tx; this.clock = clock;
        var now = ZonedDateTime.now(clock).withZoneSameInstant(INDIA);
        today = now.toLocalDate();
        Map<String, Object> s = settings();
        LocalDate due = now.getHour() >= i(s, "cutoffHour") ? today.plusDays(1) : today;
        if (s.get("lockedThrough") == null || LocalDate.parse((String) s.get("lockedThrough")).isBefore(due)) { alone(tx); s = settings(); closeDays(s, due); s = settings(); }
        LocalDate done = LocalDate.parse((String) s.get("lockedThrough"));
        lock = done.isAfter(due) ? done : due;      // last day that customers can no longer change
        set = s;
    }
    /** Changes wait for each other, so two people can never buy the same last litre. */
    static void alone(Db.Tx tx) throws SQLException { tx.one("SELECT pg_advisory_xact_lock(7001)::text"); }

    private Map<String, Object> settings() throws SQLException {
        return tx.one("SELECT ordering_open \"orderingOpen\", daily_limit \"dailyLimit\", paneer_limit \"paneerLimit\", tank_litres \"tankLitres\", cutoff_hour \"cutoffHour\", slot, phone, upi, fssai, min_fat \"minFat\", min_snf \"minSnf\", max_temp \"maxTemp\", base_rate \"baseRate\", base_fat \"baseFat\", base_snf \"baseSnf\", fat_step \"fatStep\", snf_step \"snfStep\", collector_rate \"collectorRate\", milk_note \"milkNote\", locked_through \"lockedThrough\" FROM settings");
    }
    /** After the deadline, subscriptions become orders. If the wallet is short, the order is held. */
    private void closeDays(Map<String, Object> s, LocalDate due) throws SQLException {
        String done = (String) s.get("lockedThrough");
        for (LocalDate d = done == null ? due : LocalDate.parse(done).plusDays(1); !d.isAfter(due); d = d.plusDays(1)) {
            String day = d.toString();
            tx.run("INSERT INTO orders (user_id, day, kind, status, litres, kg, amount) SELECT user_id, ?::date, 'plan', CASE WHEN wallet(user_id) >= amount THEN 'scheduled' ELSE 'held' END, litres, kg, amount FROM (SELECT user_id, " + PLAN_ITEMS + " FROM plan_lines(?::date, ?::date) WHERE NOT away GROUP BY user_id) t ON CONFLICT DO NOTHING", day, day, day);
            tx.run("INSERT INTO order_items SELECT o.id, p.product_id, p.name, p.kind, p.size, p.qty, p.price FROM plan_lines(?::date, ?::date) p JOIN orders o ON o.user_id = p.user_id AND o.day = p.day AND o.kind = 'plan' WHERE NOT p.away AND NOT EXISTS (SELECT 1 FROM order_items x WHERE x.order_id = o.id)", day, day);
            tx.run("UPDATE settings SET locked_through = ?::date", day);
        }
    }

    static int i(Map<String, Object> m, String k) { return ((Number) m.get(k)).intValue(); }
    static BigDecimal n(Map<String, Object> m, String k) { return new BigDecimal(m.get(k).toString()); }
    static boolean b(Map<String, Object> m, String k) { return Boolean.TRUE.equals(m.get(k)); }
    String time() { return ZonedDateTime.now(clock).withZoneSameInstant(INDIA).toLocalTime().toString().substring(0, 5); }
    long wallet(long user) throws SQLException { return tx.number("SELECT wallet(?)", user); }
    BigDecimal inTank() throws SQLException { return new BigDecimal(tx.value("SELECT in_tank()").toString()); }
    void mustBeOpen() { if (!b(set, "orderingOpen")) throw fail("Ordering has not opened yet. Your account is ready, so check back soon."); }

    /** Price paid to farmers: the base rate, plus or minus a step for every 0.1% of fat and SNF. */
    int milkRate(BigDecimal fat, BigDecimal snf) {
        return n(set, "baseRate").add(fat.subtract(n(set, "baseFat")).multiply(BigDecimal.TEN).multiply(n(set, "fatStep"))).add(snf.subtract(n(set, "baseSnf")).multiply(BigDecimal.TEN).multiply(n(set, "snfStep"))).setScale(0, RoundingMode.HALF_UP).max(BigDecimal.ZERO).intValue();
    }

    interface Change { void run() throws SQLException; }
    /** Makes a change, then undoes it if it takes any of the next 30 days over the daily limit. */
    void withinLimit(Change change) throws SQLException {
        var before = loads(); change.run(); var after = loads();
        String[][] kinds = {{"litres", "dailyLimit", "milk", "litres"}, {"kg", "paneerLimit", "paneer", "kg"}};
        for (String[] k : kinds) for (var e : after.entrySet()) {
            BigDecimal max = n(set, k[1]), was = before.containsKey(e.getKey()) ? n(before.get(e.getKey()), k[0]) : BigDecimal.ZERO, is = n(e.getValue(), k[0]);
            if (is.compareTo(max) > 0 && is.compareTo(was) > 0) throw fail("We don't have enough " + k[2] + " on " + e.getKey() + " for this. " + plain(max.subtract(was).max(BigDecimal.ZERO)) + " " + k[3] + " are still free that day. Try a smaller quantity or another day.");
        }
    }
    private SortedMap<String, Map<String, Object>> loads() throws SQLException {
        var out = new TreeMap<String, Map<String, Object>>();
        for (var r : tx.list("SELECT * FROM day_loads(?::date, ?::date, ?::date)", lock.plusDays(1).toString(), lock.plusDays(30).toString(), lock.toString())) out.put((String) r.get("day"), r);
        return out;
    }

    Map<String, Object> home(Map<String, Object> user) throws SQLException {
        var s = new LinkedHashMap<String, Object>();
        for (String k : List.of("phone", "upi", "fssai", "milkNote", "orderingOpen", "cutoffHour", "slot")) s.put(k, set.get(k));
        s.put("pilot", "1".equals(System.getenv("PILOT")));
        var out = new LinkedHashMap<String, Object>();
        out.put("user", user == null ? null : Map.of("id", user.get("id"), "name", user.get("name"), "role", user.get("role"), "phone", user.get("phone")));
        out.put("products", tx.list("SELECT id, name, kind, size, price, active FROM products WHERE active ORDER BY id"));
        out.put("areas", tx.list("SELECT id, name, stop, stop_time \"time\", active FROM areas WHERE active ORDER BY id"));
        out.put("settings", s); out.put("today", today.toString()); out.put("first", lock.plusDays(1).toString());
        return out;
    }

    /** Checks address details. Returns name, type, address, landmark, area and how the customer gets the milk. */
    Object[] profile(In d) throws SQLException {
        String name = d.text("name", "your name", 80), address = d.text("address", "your flat or house number and street", 200), landmark = d.text("landmark", "the landmark", 120, false);
        var area = d.has("areaId") ? tx.one("SELECT id, stop FROM areas WHERE id = ? AND active", d.id("areaId", "Area")) : null;
        if (area == null) throw fail("Choose your area.");
        String mode = d.pick("mode", "door", "atm");
        if (mode.equals("atm") && area.get("stop").equals("")) throw fail("The milk ATM has no stop in this area yet. Choose home delivery.");
        return new Object[] {name, d.pick("type", "home", "shop", "society"), address, landmark, area.get("id"), mode};
    }
    void phoneFree(String phone) throws SQLException { if (tx.one("SELECT id FROM users WHERE phone = ?", phone) != null) throw fail("This mobile number already has an account. Sign in instead."); }
    long addCustomer(In d) throws SQLException {
        Object[] p = profile(d); String phone = phone(d.str("phone")); phoneFree(phone);
        tx.run("INSERT INTO users (role, phone, name, type, address, landmark, area_id, mode, joined) VALUES ('customer', ?, ?, ?, ?, ?, ?, ?, ?::date)", phone, p[0], p[1], p[2], p[3], p[4], p[5], today.toString());
        return tx.number("SELECT id FROM users WHERE phone = ?", phone);
    }
    long addUser(String role, String name, String phone, Integer farmer) throws SQLException {
        phoneFree(phone);
        tx.run("INSERT INTO users (role, name, phone, farmer_id, joined) VALUES (?, ?, ?, ?::int, ?::date)", role, name, phone, farmer == null ? null : farmer.toString(), today.toString());
        return tx.number("SELECT id FROM users WHERE phone = ?", phone);
    }
}
