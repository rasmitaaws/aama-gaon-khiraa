package com.freshmilk.dairy;

import static com.freshmilk.dairy.In.*;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/** What a signed-in customer can do. */
class Customer {
    private final Dairy d; private final Db.Tx tx; private final long me;
    Customer(Dairy d, long me) { this.d = d; this.tx = d.tx; this.me = me; }

    Object run(String action, In in) throws SQLException {
        switch (action) {
            case "me": return me();
            case "saveProfile": { Object[] p = d.profile(in); tx.run("UPDATE users SET name = ?, type = ?, address = ?, landmark = ?, area_id = ?, mode = ? WHERE id = ?", p[0], p[1], p[2], p[3], p[4], p[5], me); break; }
            case "saveSub": saveSub(in); break;
            case "endSub": if (tx.run("UPDATE subs SET active = false WHERE id = ? AND user_id = ?", in.id("id", "Subscription"), me) == 0) throw gone("Subscription"); break;
            case "skip": skip(in); break;
            case "pause": pause(in); break;
            case "unpause": d.withinLimit(() -> tx.run("UPDATE users SET pause_from = NULL, pause_to = NULL WHERE id = ?", me)); break;
            case "placeOrder": placeOrder(in); break;
            case "cancelOrder":
                if (tx.run("UPDATE orders SET status = 'cancelled' WHERE id = ? AND user_id = ? AND kind = 'once' AND status = 'scheduled' AND day > ?::date", in.id("id", "Order"), me, d.lock.toString()) == 0) throw fail("It is too late to cancel this order. Call us instead."); break;
            case "reportPayment": reportPayment(in); break;
            default: throw fail("You cannot do that from this account.");
        }
        return Map.of();
    }

    private Object me() throws SQLException {
        String L = d.lock.toString(), t = d.today.toString();
        var out = new LinkedHashMap<String, Object>();
        var p = tx.one("SELECT id, name, phone, type, address, landmark, area_id \"areaId\", mode, CASE WHEN pause_from IS NOT NULL THEN json_build_object('from', pause_from, 'to', pause_to) END pause FROM users WHERE id = ?", me);
        out.put("profile", p);
        out.put("days", tx.list("""
            SELECT g.d::date date, g.d::date <= ?::date locked, COALESCE(f.litres, 0) + COALESCE(p.litres, 0) litres, COALESCE(f.kg, 0) + COALESCE(p.kg, 0) kg, COALESCE(f.held, false) held,
              p.day IS NOT NULL plan, p.day IS NOT NULL AND p.away skipped, COALESCE(g.d::date BETWEEN u.pause_from AND u.pause_to, false) paused
            FROM users u CROSS JOIN generate_series(?::timestamp, ?::timestamp, interval '1 day') g(d)
            LEFT JOIN (SELECT day, sum(litres) FILTER (WHERE status <> 'held') litres, sum(kg) FILTER (WHERE status <> 'held') kg, bool_or(status = 'held') held FROM orders WHERE user_id = ? AND status <> 'cancelled' GROUP BY day) f ON f.day = g.d::date
            LEFT JOIN (SELECT day, bool_or(away) away, sum(size * qty) FILTER (WHERE kind = 'milk' AND NOT away) litres, sum(size * qty) FILTER (WHERE kind = 'paneer' AND NOT away) kg FROM plan_lines(?::date + 1, ?::date) WHERE user_id = ? GROUP BY day) p ON p.day = g.d::date
            WHERE u.id = ? ORDER BY 1""", L, t, d.today.plusDays(13).toString(), me, L, d.today.plusDays(13).toString(), me, me));
        long wallet = d.wallet(me), left = wallet; String lowOn = "";
        for (var r : tx.list("SELECT day, sum(qty * price) amount FROM plan_lines(?::date + 1, ?::date + 30) WHERE user_id = ? AND NOT away GROUP BY day ORDER BY day", L, L, me))
            if ((left -= ((Number) r.get("amount")).longValue()) < 0) { lowOn = (String) r.get("day"); break; }
        out.put("first", d.lock.plusDays(1).toString()); out.put("wallet", wallet); out.put("lowOn", lowOn);
        out.put("subs", tx.list("SELECT id, product_id \"productId\", qty, pattern, days, start_on \"start\" FROM subs WHERE user_id = ? AND active ORDER BY id", me));
        out.put("orders", tx.list("SELECT id, day date, kind, status, litres, kg, amount, " + Dairy.ITEMS + " FROM orders o WHERE user_id = ? ORDER BY day DESC, id DESC LIMIT 60", me));
        out.put("payments", tx.list("SELECT id, amount, method, ref, status, to_char(at AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD\"T\"HH24:MI') at FROM payments WHERE user_id = ? ORDER BY id DESC LIMIT 30", me));
        return out;
    }

    private Map<String, Object> product(In in) throws SQLException {
        var p = in.has("productId") ? tx.one("SELECT id, name, kind, size, price FROM products WHERE id = ? AND active", in.id("productId", "Product")) : null;
        if (p == null) throw fail("Choose a pack size.");
        return p;
    }
    private void saveSub(In in) throws SQLException {
        d.mustBeOpen();
        var p = product(in); int qty = in.whole("qty", "a quantity", 1, 200);
        String pattern = in.str("pattern"), days = "";
        if (!List.of("daily", "alternate", "days").contains(pattern)) throw fail("Choose how often you want milk.");
        if (pattern.equals("days")) {
            days = in.many("days").stream().map(x -> id(x, "Day")).filter(x -> x >= 0 && x < 7).distinct().sorted().map(String::valueOf).collect(Collectors.joining(","));
            if (days.isEmpty()) throw fail("Choose at least one day of the week.");
        }
        Long old = in.has("id") ? (Long) in.id("id", "Subscription") : null;
        var was = old == null ? null : tx.one("SELECT start_on FROM subs WHERE id = ? AND user_id = ? AND active", old, me);
        if (old != null && was == null) throw gone("Subscription");
        LocalDate start = in.date("start", "a start date"), first = d.lock.plusDays(1);
        if (!(was != null && was.get("start_on").equals(start.toString())) && (start.isBefore(first) || start.isAfter(first.plusDays(29)))) throw fail("Choose a start date from " + first + " to " + first.plusDays(29) + ".");
        String ds = days;
        d.withinLimit(() -> {
            if (old == null) tx.run("INSERT INTO subs (user_id, product_id, qty, pattern, days, start_on) VALUES (?, ?, ?, ?, string_to_array(?, ',')::int[], ?::date)", me, p.get("id"), qty, pattern, ds, start.toString());
            else tx.run("UPDATE subs SET product_id = ?, qty = ?, pattern = ?, days = string_to_array(?, ',')::int[], start_on = ?::date WHERE id = ?", p.get("id"), qty, pattern, ds, start.toString(), old);
        });
    }
    private void skip(In in) throws SQLException {
        LocalDate x = in.date("date", "a date");
        if (!x.isAfter(d.lock)) throw fail("It is too late to change this delivery. Call us instead.");
        if (x.isAfter(d.today.plusDays(60))) throw fail("Choose a date in the next 60 days.");
        if (in.yes("on")) tx.run("INSERT INTO skips VALUES (?, ?::date) ON CONFLICT DO NOTHING", me, x.toString());
        else d.withinLimit(() -> tx.run("DELETE FROM skips WHERE user_id = ? AND day = ?::date", me, x.toString()));
    }
    private void pause(In in) throws SQLException {
        LocalDate from = in.date("from", "the first day away"), to = in.date("to", "the last day away");
        if (!from.isAfter(d.lock)) throw fail("The earliest you can pause is " + d.lock.plusDays(1) + ".");
        if (to.isBefore(from)) throw fail("The last day must be on or after the first day.");
        if (to.isAfter(from.plusDays(180))) throw fail("Pause for up to 180 days. Unsubscribe if you will be away longer.");
        d.withinLimit(() -> tx.run("UPDATE users SET pause_from = ?::date, pause_to = ?::date WHERE id = ?", from.toString(), to.toString(), me));
    }
    private void placeOrder(In in) throws SQLException {
        d.mustBeOpen();
        var p = product(in); int qty = in.whole("qty", "a quantity", 1, 200); LocalDate on = in.date("date", "a delivery date");
        if (!on.isAfter(d.lock) || on.isAfter(d.lock.plusDays(14))) throw fail("Choose a delivery date from " + d.lock.plusDays(1) + " to " + d.lock.plusDays(14) + ".");
        int cost = Dairy.i(p, "price") * qty; long wallet = d.wallet(me);
        if (wallet < cost) throw fail("This costs " + rupees(cost) + " and your wallet has " + rupees(wallet) + ". Add money first.");
        d.withinLimit(() -> tx.run("""
            WITH p AS (SELECT * FROM products WHERE id = ?), o AS (INSERT INTO orders (user_id, day, kind, status, litres, kg, amount)
              SELECT ?, ?::date, 'once', 'scheduled', CASE WHEN kind = 'milk' THEN size * ? ELSE 0 END, CASE WHEN kind = 'paneer' THEN size * ? ELSE 0 END, price * ? FROM p RETURNING id)
            INSERT INTO order_items SELECT o.id, p.id, p.name, p.kind, p.size, ?, p.price FROM o, p""", p.get("id"), me, on.toString(), qty, qty, qty, qty));
    }
    private void reportPayment(In in) throws SQLException {
        d.mustBeOpen();
        String ref = in.text("ref", "the UPI reference number", 40); int amount = in.paise("amount", "the amount paid", 1, 100000);
        if (tx.one("SELECT id FROM payments WHERE lower(ref) = lower(?) AND method = 'UPI' AND status <> 'rejected'", ref) != null) throw fail("This reference number has already been sent.");
        tx.run("INSERT INTO payments (user_id, amount, method, ref, status, at) VALUES (?, ?, 'UPI', ?, 'pending', ?::timestamptz)", me, amount, ref, d.clock.instant().toString());
    }
}
