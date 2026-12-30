package com.freshmilk.dairy;

import java.sql.DriverManager;
import java.time.*;
import java.util.*;

/** Checks the rules against a real PostgreSQL. Uses the empty database in TEST_DB_URL and wipes it for each check. */
public class DairyTest {
    static Instant now; static Db db; static Api api; static String admin; static int passed;
    static final Clock CLOCK = new Clock() { public ZoneId getZone() { return ZoneOffset.UTC; } public Clock withZone(ZoneId z) { return this; } public Instant instant() { return now; } };

    static void go(String t) { now = OffsetDateTime.parse(t + ":00+05:30").toInstant(); }
    static Map<String, Object> m(Object... kv) { var m = new LinkedHashMap<String, Object>(); for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]); return m; }
    static Map<String, Object> plus(Map<String, Object> a, Object... kv) { var o = new LinkedHashMap<>(a); o.putAll(m(kv)); return o; }
    /** Sends data through JSON both ways, as the website does. */
    @SuppressWarnings("unchecked") static Map<String, Object> call(String token, String action, Map<String, Object> d) { return Db.GSON.fromJson(Db.GSON.toJson(api.call(action, Db.GSON.fromJson(Db.GSON.toJson(d), LinkedHashMap.class), token, "t").body()), LinkedHashMap.class); }
    static Map<String, Object> call(String token, String action, Object... kv) { return call(token, action, m(kv)); }
    @SuppressWarnings("unchecked") static List<Map<String, Object>> l(Object o) { return (List<Map<String, Object>>) o; }
    @SuppressWarnings("unchecked") static Map<String, Object> o(Object o) { return (Map<String, Object>) o; }
    static void eq(Object want, Object got) { if (want instanceof Number a && got instanceof Number b ? a.doubleValue() != b.doubleValue() : !Objects.equals(want, got)) throw new AssertionError("wanted " + want + ", got " + got); }
    static void refuses(String words, Runnable r) { try { r.run(); } catch (UserError e) { if (e.getMessage().matches("(?s).*(" + words + ").*")) return; throw new AssertionError("wanted '" + words + "', got '" + e.getMessage() + "'"); } throw new AssertionError("should refuse: " + words); }
    static Object wallet(String t) { return call(t, "me").get("wallet"); }
    static Map<String, Object> plan(Object... kv) { return plus(m("productId", 2, "qty", 2, "pattern", "daily", "start", "2027-01-05"), kv); }

    static int made;
    /** Makes a session without the slow password step. */
    static String session(long id, String role) { return db.tx(tx -> { String t = Auth.startSession(tx, id, role); tx.run("UPDATE sessions SET expires = now() + interval '10 years'"); return t; }); }
    static String customer(int rupees) {
        String ph = "90000001" + (10 + made++); long id = db.tx(tx -> new Dairy(tx, CLOCK).addCustomer(new In(m("name", "C" + made, "phone", ph, "address", "x", "areaId", 1))));
        if (rupees > 0) call(admin, "addPayment", "userId", id, "amount", rupees);
        return session(id, "customer");
    }
    static void set(Object... kv) { var s = o(call(admin, "setup").get("settings")); call(admin, "saveSettings", plus(plus(s, "baseRate", 50, "fatStep", 0.5, "snfStep", 0.25, "collectorRate", 2, "orderingOpen", true), kv)); }

    static void check(String name, Runnable r) throws Exception {
        db.tx(tx -> { try (var s = tx.c().createStatement()) { s.execute("DROP SCHEMA public CASCADE; CREATE SCHEMA public"); } return null; });
        go("2027-01-04T10:00"); Main.schema(db); Main.schema(db);
        long id = db.tx(tx -> new Dairy(tx, CLOCK).addUser("admin", "A", "9000000001", null)); admin = session(id, "admin"); set();
        r.run(); passed++; System.out.println("ok  " + name);
    }

    public static void main(String[] a) throws Exception {
        String url = Main.env("TEST_DB_URL", "jdbc:postgresql://localhost:5432/dairy_test"), user = Main.env("DB_USER", "dairy"), pw = Main.env("DB_PASSWORD", "");
        if (!url.contains("test")) throw new IllegalStateException("TEST_DB_URL must name a test database, because it is wiped");
        db = new Db(() -> DriverManager.getConnection(url, user, pw), 8); api = new Api(db, CLOCK);

        check("subscription becomes a paid order at the deadline", () -> {
            String u = customer(5000); call(u, "saveSub", plan());
            eq(false, call(admin, "day", "date", "2027-01-05").get("locked"));
            go("2027-01-04T18:01"); var d = call(admin, "day", "date", "2027-01-05"); var x = l(d.get("orders"));
            eq(true, d.get("locked")); eq(1, x.size()); eq(14000, x.get(0).get("amount")); eq(1, l(x.get(0).get("items")).size()); Object id = x.get(0).get("id");
            refuses("too late", () -> call(u, "skip", "date", "2027-01-05", "on", true));
            refuses("only on its day", () -> call(admin, "mark", "ids", List.of(id), "status", "delivered"));
            go("2027-01-05T07:00"); call(admin, "mark", "ids", List.of(id), "status", "delivered"); eq(486000, wallet(u));
            call(u, "reportPayment", "amount", 100, "ref", "R1"); eq(486000, wallet(u)); refuses("already", () -> call(u, "reportPayment", "amount", 100, "ref", "r1"));
            call(admin, "reviewPayment", "id", l(call(admin, "payments").get("payments")).get(0).get("id"), "ok", true); eq(496000, wallet(u));
            call(admin, "mark", "ids", List.of(id), "status", "missed"); eq(510000, wallet(u));
            Object uid = l(call(admin, "customers").get("customers")).get(0).get("id");
            refuses("only", () -> call(admin, "addPayment", "userId", uid, "amount", 5101, "method", "Refund")); call(admin, "addPayment", "userId", uid, "amount", 5100, "method", "Refund"); eq(0, wallet(u));
            refuses("enough money", () -> call(admin, "mark", "ids", List.of(id), "status", "delivered"));
        });
        check("orders are made up after the site was off, without duplicates", () -> {
            String u = customer(5000); call(u, "saveSub", plan("pattern", "alternate")); go("2027-01-09T10:00"); call(null, "home"); call(null, "home");
            eq(List.of("2027-01-09", "2027-01-07", "2027-01-05"), l(call(u, "me").get("orders")).stream().map(x -> x.get("date")).toList());
        });
        check("skip, pause and chosen weekdays", () -> {
            String u = customer(5000); call(u, "saveSub", plan("pattern", "days", "days", List.of("2", "3", "4", "5")));
            call(u, "skip", "date", "2027-01-06", "on", true); call(u, "pause", "from", "2027-01-08", "to", "2027-01-12");
            var days = l(call(u, "me").get("days")); eq(14, days.size()); eq(true, days.get(2).get("skipped")); eq(0, days.get(2).get("litres")); eq(2, days.get(1).get("litres")); eq(true, days.get(4).get("paused"));
            go("2027-01-13T10:00"); eq(List.of("2027-01-13", "2027-01-07", "2027-01-05"), l(call(u, "me").get("orders")).stream().map(x -> x.get("date")).toList());
        });
        check("daily limit stops new, bigger and resumed subscriptions", () -> {
            String u = customer(5000), v = customer(5000); set("dailyLimit", 10); call(u, "saveSub", plan("qty", 8));
            refuses("enough milk", () -> call(v, "saveSub", plan("qty", 3))); eq(0, l(call(v, "me").get("subs")).size());
            refuses("enough milk", () -> call(v, "placeOrder", "productId", 2, "qty", 3, "date", "2027-01-05")); eq(500000, wallet(v));
            call(u, "pause", "from", "2027-01-05", "to", "2027-03-30"); call(v, "saveSub", plan("qty", 9)); refuses("enough milk", () -> call(u, "unpause")); eq(true, o(call(u, "me").get("profile")).get("pause") != null);
        });
        check("two people cannot buy the same last litres", () -> {
            set("dailyLimit", 10); var us = new ArrayList<String>(); for (int i = 0; i < 12; i++) us.add(customer(1000));
            long won = us.parallelStream().filter(u -> { try { call(u, "placeOrder", "productId", 2, "qty", 2, "date", "2027-01-06"); return true; } catch (UserError e) { return false; } }).count(); eq(5, won);
        });
        check("people see and change only their own records", () -> {
            String u = customer(5000), v = customer(0); call(u, "saveSub", plan()); Object sub = l(call(u, "me").get("subs")).get(0).get("id");
            refuses("not found", () -> call(v, "endSub", "id", sub)); refuses("not found", () -> call(v, "saveSub", plan("id", sub))); refuses("cannot", () -> call(v, "day")); refuses("Sign in", () -> call(null, "me")); refuses("Only the admin", () -> call(u, "resetPassword", "id", 1));
            call(admin, "setCustomer", "id", o(call(u, "me").get("profile")).get("id")); refuses("Sign in", () -> call(u, "me"));
        });
        check("without money the delivery is held until the wallet is topped up", () -> {
            String u = customer(0); call(u, "saveSub", plan()); eq("2027-01-05", call(u, "me").get("lowOn")); refuses("Add money", () -> call(u, "placeOrder", "productId", 1, "qty", 1, "date", "2027-01-06"));
            go("2027-01-04T19:00"); var x = l(call(admin, "day", "date", "2027-01-05").get("orders")).get(0); eq("held", x.get("status")); eq(0, wallet(u));
            refuses("enough money", () -> call(admin, "mark", "ids", List.of(x.get("id")), "status", "scheduled")); call(admin, "addPayment", "userId", o(x.get("customer")).get("id"), "amount", 140); call(admin, "mark", "ids", List.of(x.get("id")), "status", "scheduled"); eq(0, wallet(u));
        });
        check("paneer has its own limit and milk ATM pickup needs a stop", () -> {
            String u = customer(9000); refuses("pack size", () -> call(u, "saveSub", plan("productId", 4))); call(admin, "saveProduct", "id", 4, "name", "Paneer, 500 g", "kind", "paneer", "size", 0.5, "price", 200, "active", true);
            refuses("enough paneer", () -> call(u, "saveSub", plan("productId", 4, "qty", 31))); call(u, "saveSub", plan("productId", 4, "qty", 30));
            var p = o(call(u, "me").get("profile")); refuses("no stop", () -> call(u, "saveProfile", plus(p, "mode", "atm"))); call(admin, "saveArea", "id", 1, "name", "Patia", "stop", "Gate", "time", "6 am", "active", "on"); call(u, "saveProfile", plus(p, "mode", "atm"));
        });
        check("milk limits, cooler balance and corrections", () -> {
            set("minFat", 3.2); call(admin, "saveFarmer", "name", "F", "village", "Village A"); var x = m("code", "1", "date", "2027-01-04", "litres", "40", "fat", "3", "snf", "8.5", "temp", "30", "accepted", "true");
            refuses("Fat is below", () -> call(admin, "addMilk", x)); call(admin, "addMilk", plus(x, "fat", 4)); eq(40, call(admin, "milk").get("tank"));
            var out = m("date", "2027-01-04", "litres", 41, "temp", 4, "areaId", "1"); refuses("Only 40", () -> call(admin, "addDispatch", out)); call(admin, "addDispatch", plus(out, "litres", 30)); call(admin, "returnMilk", "id", 1, "returned", 5); eq(15, call(admin, "milk").get("tank"));
            refuses("left the cooler", () -> call(admin, "removeMilk", "id", 1)); refuses("No farmer", () -> call(admin, "addMilk", plus(x, "code", "99"))); refuses("room for", () -> call(admin, "addMilk", plus(x, "fat", 4, "litres", 990, "shift", "morning")));
        });
        check("milk is not accepted before the price is set", () -> {
            db.tx(tx -> tx.run("UPDATE settings SET base_rate = 0")); call(admin, "saveFarmer", "name", "F", "village", "Gop"); var x = m("code", 1, "date", "2027-01-04", "litres", 5, "fat", 4, "snf", 8.5, "temp", 30, "accepted", "true");
            refuses("price is not set", () -> call(admin, "addMilk", x)); eq(true, call(admin, "day").get("todo").toString().contains("milk price"));
        });
        check("farmers are paid by quality, billed once and paid once", () -> {
            eq(2, call(admin, "importFarmers", "list", "Hari, Village A, 9123456789, hari@upi\nKuni\tGop").get("added")); refuses("Line 2", () -> call(admin, "importFarmers", "list", "Ok, Gop\nBad")); eq(2, l(call(admin, "farmers").get("farmers")).size());
            var x = m("code", 1, "date", "2027-01-04", "litres", 10, "fat", 4.5, "snf", 8.3, "temp", 30, "accepted", "true"); call(admin, "addMilk", x); eq(5200, l(call(admin, "milk").get("milk")).get(0).get("rate")); refuses("already recorded", () -> call(admin, "addMilk", x));   // 50 + 5 x 0.50 - 2 x 0.25
            call(admin, "addMilk", plus(x, "shift", "morning")); call(admin, "removeMilk", "id", 2); call(admin, "addMilk", plus(x, "shift", "morning", "fat", 4, "snf", 8.5));
            var p = m("from", "2027-01-01", "to", "2027-01-04"); eq(1, call(admin, "makeBills", p).get("made")); refuses("no unbilled", () -> call(admin, "makeBills", p)); var b = l(call(admin, "bills").get("bills")).get(0); eq(102000, b.get("amount")); eq(4.25, b.get("fat"));
            refuses("on a bill", () -> call(admin, "removeMilk", "id", 1)); refuses("reference", () -> call(admin, "payBill", "id", 1, "method", "UPI")); call(admin, "payBill", "id", 1, "method", "UPI", "ref", "X1", "deduction", 20, "reason", "Advance"); refuses("already paid", () -> call(admin, "payBill", "id", 1, "method", "Cash"));
            var login = call(admin, "farmerLogin", "id", 1); String t = api.call("login", m("phone", "91234 56789", "password", login.get("password")), null, "t").token(); var s = call(t, "supply"); eq(0, s.get("due")); eq(2, l(s.get("milk")).size()); refuses("cannot", () -> call(t, "bills"));
        });
        check("the collection centre login can only enter milk", () -> {
            call(admin, "saveFarmer", "name", "F", "village", "Gop"); refuses("Only the admin", () -> call(customer(0), "staffLogin", "name", "S", "phone", "9111111111"));
            var made = call(admin, "staffLogin", "name", "S", "phone", "9111111111"); String t = api.call("login", m("phone", "9111111111", "password", made.get("password")), null, "t").token();
            call(t, "addMilk", "code", 1, "date", "2027-01-04", "litres", 5, "fat", 4, "snf", 8.5, "temp", 30, "accepted", "true"); eq(5, call(t, "milk").get("tank"));
            for (String x : List.of("day", "customers", "payments", "farmers", "bills", "setup", "saveSettings", "addPayment", "payBill", "me", "supply")) refuses("cannot do that", () -> call(t, x)); refuses("Only the admin", () -> call(t, "staffLogin", "name", "Z", "phone", "9222222222"));
            Api shut = new Api(db, CLOCK, Set.of("10.0.0.5")); refuses("only at the collection centre", () -> shut.call("milk", m(), t, "1.2.3.4")); shut.call("milk", m(), t, "10.0.0.5"); shut.call("day", m(), admin, "1.2.3.4");
            call(admin, "setStaff", "id", l(call(admin, "setup").get("staff")).get(0).get("id")); refuses("Sign in", () -> call(t, "milk"));
        });
        check("the collector earns a commission on accepted milk, paid once", () -> {
            call(admin, "importFarmers", "list", "A, Gop\nB, Gop\nC, Gop"); call(admin, "staffLogin", "name", "S", "phone", "9111111111"); Object sid = l(call(admin, "setup").get("staff")).get(0).get("id"); String t = session(((Number) sid).longValue(), "staff");
            var x = m("code", 1, "date", "2027-01-04", "litres", 10.5, "fat", 4, "snf", 8.5, "temp", 30, "accepted", "true"); call(t, "addMilk", x); call(t, "addMilk", plus(x, "code", 2, "accepted", "false"));
            call(admin, "addMilk", plus(x, "code", 2, "litres", 5)); eq(2100, o(call(t, "milk").get("mine")).get("amount")); call(admin, "addMilk", plus(x, "code", 3, "litres", 2, "collectorId", sid));
            var c = l(call(admin, "bills").get("collectors")).get(0); eq(2500, c.get("amount")); eq(12.5, c.get("litres")); eq(52500, l(call(admin, "milk").get("milk")).get(3).get("amount"));
            refuses("reference", () -> call(admin, "payCommission", "id", sid, "amount", 2500, "method", "UPI")); refuses("More milk", () -> call(admin, "payCommission", "id", sid, "amount", 2100, "method", "Cash")); refuses("cannot do that", () -> call(t, "payCommission", "id", sid, "amount", 2500));
            call(admin, "payCommission", "id", sid, "amount", 2500, "method", "Cash"); eq(0, l(call(admin, "bills").get("collectors")).size()); eq(2500, l(call(admin, "bills").get("commissions")).get(0).get("amount")); eq(0, o(call(t, "milk").get("mine")).get("amount"));
            refuses("already been paid", () -> call(t, "removeMilk", "id", 1)); refuses("Nothing is owed", () -> call(admin, "payCommission", "id", sid, "amount", 0, "method", "Cash"));
        });
        check("buyers never receive the farmer price or the commission", () -> {
            set("baseRate", 41.13, "collectorRate", 2.19); String u = customer(500); call(u, "saveSub", plan());
            for (String who : new String[] {u, null}) for (String page : who == null ? List.of("home") : List.of("home", "me")) {
                String sent = Db.GSON.toJson(call(who, page));
                for (String secret : List.of("4113", "219", "41.13", "2.19", "baseRate", "fatStep", "snfStep", "collectorRate", "commission", "chart")) if (sent.contains(secret)) throw new AssertionError(page + " shows " + secret);
            }
            for (String x : List.of("setup", "milk", "supply", "bills", "farmers")) refuses("cannot do that", () -> call(u, x));
        });
        check("accounts: sign up, wrong password, change password, sign out", () -> {
            var d = m("name", "N", "phone", "9876543210", "password", "first-pass", "address", "x", "areaId", "1"); refuses("8 characters", () -> api.call("signup", plus(d, "password", "short"), null, "t")); String t = api.call("signup", d, null, "t").token(); eq(0, wallet(t)); refuses("already has", () -> api.call("signup", d, null, "t"));
            refuses("wrong", () -> api.call("login", m("phone", "9876543210", "password", "nope-nope"), null, "t")); String t2 = api.call("changePassword", m("old", "first-pass", "password", "second-pass"), t, "t").token(); refuses("Sign in", () -> call(t, "me")); eq(0, wallet(t2)); api.call("logout", m(), t2, "t"); refuses("Sign in", () -> call(t2, "me"));
            eq("Admin password changed.", api.saveAdmin("9000000001", "", "admin-pass")); for (int i = 0; i < 8; i++) try { api.call("login", m("phone", "9000000001", "password", "bad-bad-bad"), null, "t"); } catch (UserError e) { } refuses("Too many", () -> api.call("login", m("phone", "9000000001", "password", "admin-pass"), null, "t"));
        });
        System.out.println(passed + " checks passed"); System.exit(0);
    }
}
