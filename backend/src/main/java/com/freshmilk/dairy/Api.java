package com.freshmilk.dairy;

import static com.freshmilk.dairy.In.*;
import java.time.Clock;
import java.util.*;

/** Every action the screens can ask for. Each runs in one transaction. */
public class Api {
    private static final Set<String> READS = Set.of("home", "me", "supply", "day", "customers", "payments", "milk", "farmers", "bills", "setup");
    /** All that a person at the collection centre can do: enter milk coming in and going out. */
    private static final Set<String> CENTRE = Set.of("milk", "addMilk", "removeMilk", "addDispatch", "returnMilk");
    private final Db db; private final Clock clock; private final Set<String> centreIps;
    public Api(Db db, Clock clock) { this(db, clock, Set.of()); }
    /** centreIps: internet addresses the collection centre login works from. Empty means anywhere. */
    public Api(Db db, Clock clock, Set<String> centreIps) { this.db = db; this.clock = clock; this.centreIps = centreIps; }

    /** token is the session to start, "" to end it, or null to leave it alone. */
    public record Reply(Object body, String token, int days) { static Reply of(Object body) { return new Reply(body, null, 0); } }

    public Reply call(String action, Map<String, Object> data, String token, String ip) {
        In in = new In(data);
        switch (action) {
            case "login": {
                Auth.limit("ip" + ip, 100, 15);
                String phone = phone(in.str("phone")); Auth.limit("ph" + phone, 8, 15);
                var u = db.tx(tx -> tx.one("SELECT id, role, pw_salt, pw_hash FROM users WHERE phone = ?", phone));
                if (!Auth.matches(u, in.raw("password"))) throw fail("The mobile number or password is wrong.");
                Auth.clear("ph" + phone);
                String role = (String) u.get("role");
                return new Reply(Map.of(), db.tx(tx -> Auth.startSession(tx, (Long) u.get("id"), role)), Auth.days(role));
            }
            case "signup": {
                Auth.limit("new" + ip, 40, 60);
                var h = Auth.hash(Auth.good(in));
                return new Reply(Map.of(), db.tx(tx -> { Dairy.alone(tx); long id = new Dairy(tx, clock).addCustomer(in); Auth.setPassword(tx, id, h); return Auth.startSession(tx, id, "customer"); }), Auth.days("customer"));
            }
            case "logout": if (token != null) db.tx(tx -> tx.run("DELETE FROM sessions WHERE token_hash = ?", Auth.sha(token))); return new Reply(Map.of(), "", 0);
            case "changePassword": {
                var u = db.tx(tx -> Auth.user(tx, token));
                if (u == null) throw fail("Sign in first.");
                Auth.limit("pw" + u.get("id"), 8, 15);
                String next = Auth.good(in);
                if (!Auth.matches(u, in.raw("old"))) throw fail("Your current password is wrong.");
                var h = Auth.hash(next); long id = (Long) u.get("id"); String role = (String) u.get("role");
                return new Reply(Map.of(), db.tx(tx -> { Auth.setPassword(tx, id, h); return Auth.startSession(tx, id, role); }), Auth.days(role));
            }
            case "resetPassword": case "farmerLogin": case "staffLogin": return Reply.of(givePassword(action, in, token));
            default: return Reply.of(db.tx(tx -> act(tx, action, in, token, ip)));
        }
    }

    private Object act(Db.Tx tx, String action, In in, String token, String ip) throws java.sql.SQLException {
        if (!READS.contains(action)) Dairy.alone(tx);
        Dairy d = new Dairy(tx, clock); var u = Auth.user(tx, token);
        if (action.equals("home")) return d.home(u);
        if (u == null) throw fail("Sign in first.");
        if (!Dairy.b(u, "active")) throw fail("This account is switched off. Call us for help.");
        switch ((String) u.get("role")) {
            case "customer": return new Customer(d, (Long) u.get("id")).run(action, in);
            case "farmer": if (action.equals("supply")) return Farmer.supply(d, (Long) u.get("farmer_id")); break;
            case "staff":
                if (!centreIps.isEmpty() && !centreIps.contains(ip)) throw fail("This login works only at the collection centre.");
                if (CENTRE.contains(action)) return new Admin(d, u).run(action, in);
                break;
            case "admin": return new Admin(d, u).run(action, in);
        }
        throw fail("You cannot do that from this account.");
    }

    /** The admin gives a customer or farmer a new password. It is shown once. */
    private Object givePassword(String action, In in, String token) {
        var admin = db.tx(tx -> Auth.user(tx, token));
        if (admin == null || !"admin".equals(admin.get("role"))) throw fail("Only the admin can do this.");
        String pw = Auth.random(6); var h = Auth.hash(pw);
        return db.tx(tx -> {
            Dairy.alone(tx);
            if (action.equals("resetPassword")) {
                var c = tx.one("SELECT id, phone FROM users WHERE id = ? AND role = 'customer'", in.id("id", "Customer"));
                if (c == null) throw gone("Customer");
                Auth.setPassword(tx, (Long) c.get("id"), h); return Map.of("password", pw, "phone", c.get("phone"));
            }
            if (action.equals("staffLogin")) {
                var s = in.has("id") ? tx.one("SELECT id, phone FROM users WHERE id = ? AND role = 'staff'", in.id("id", "Staff member")) : null;
                if (in.has("id") && s == null) throw gone("Staff member");
                String phone = s != null ? (String) s.get("phone") : phone(in.str("phone"));
                Auth.setPassword(tx, s != null ? (Long) s.get("id") : new Dairy(tx, clock).addUser("staff", in.text("name", "a name", 80), phone, null), h);
                return Map.of("password", pw, "phone", phone);
            }
            var f = tx.one("SELECT id, name, phone FROM farmers WHERE id = ?", in.id("id", "Farmer"));
            if (f == null) throw gone("Farmer");
            var u = tx.one("SELECT id, phone FROM users WHERE farmer_id = ?", f.get("id"));
            if (u == null && f.get("phone").equals("")) throw fail("Add the farmer's mobile number first.");
            long id = u != null ? (Long) u.get("id") : new Dairy(tx, clock).addUser("farmer", (String) f.get("name"), (String) f.get("phone"), ((Long) f.get("id")).intValue());
            Auth.setPassword(tx, id, h); return Map.of("password", pw, "phone", u != null ? u.get("phone") : f.get("phone"));
        });
    }

    /** Used from the command line to make the first admin or change the admin's password. */
    public String saveAdmin(String phone, String name, String password) {
        String ph = phone(phone); var h = Auth.hash(Auth.good(new In(Map.of("password", password))));
        return db.tx(tx -> {
            var u = tx.one("SELECT id, role FROM users WHERE phone = ?", ph);
            if (u != null && !"admin".equals(u.get("role"))) throw fail("This number belongs to another account. Use a different number.");
            long id = u != null ? (Long) u.get("id") : new Dairy(tx, clock).addUser("admin", new In(Map.of("name", name)).text("name", "a name", 80), ph, null);
            Auth.setPassword(tx, id, h); return u != null ? "Admin password changed." : "Admin account created.";
        });
    }
}
