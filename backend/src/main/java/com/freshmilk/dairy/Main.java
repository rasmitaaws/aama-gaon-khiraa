package com.freshmilk.dairy;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.*;
import java.time.Clock;

public class Main {
    static String env(String k, String or) { String v = System.getenv(k); return v == null || v.isBlank() ? or : v; }

    /** Hosts give one address such as postgresql://user:password@host/name?sslmode=require. Java wants it in three parts. */
    static String[] database(String address) {
        java.net.URI u = java.net.URI.create(address.trim());
        String[] who = u.getRawUserInfo().split(":", 2);
        String host = u.getHost().replaceFirst("-pooler\\.", "."), query = u.getRawQuery() != null && u.getRawQuery().contains("sslmode=") ? "?" + u.getRawQuery().replaceAll("&?channel_binding=[^&]*", "").replaceFirst("^&", "") : "";
        return new String[] {"jdbc:postgresql://" + host + ":" + (u.getPort() < 0 ? 5432 : u.getPort()) + u.getRawPath() + query, plain(who[0]), plain(who.length > 1 ? who[1] : "")};
    }
    private static String plain(String v) { return java.net.URLDecoder.decode(v.replace("+", "%2B"), StandardCharsets.UTF_8); }

    static void schema(Db db) throws IOException {
        String sql;
        try (InputStream in = Main.class.getResourceAsStream("/schema.sql")) { sql = new String(in.readAllBytes(), StandardCharsets.UTF_8); }
        db.tx(tx -> { Dairy.alone(tx); try (Statement s = tx.c().createStatement()) { s.execute(sql); } return null; });
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("sun.net.httpserver.maxReqTime", "30"); System.setProperty("sun.net.httpserver.maxRspTime", "60");
        String[] whole = env("DATABASE_URL", "").isEmpty() ? null : database(env("DATABASE_URL", ""));
        String url = whole != null ? whole[0] : env("DB_URL", "jdbc:postgresql://localhost:5432/dairy"), user = whole != null ? whole[1] : env("DB_USER", "dairy"), pw = whole != null ? whole[2] : env("DB_PASSWORD", "");
        Db db = new Db(() -> DriverManager.getConnection(url, user, pw), 8);
        schema(db);
        Api api = new Api(db, Clock.systemUTC(), java.util.Arrays.stream(env("CENTRE_IPS", "").split(",")).map(String::trim).filter(s -> !s.isEmpty()).collect(java.util.stream.Collectors.toSet()));
        if (args.length > 0 && args[0].equals("create-admin")) {
            var in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            System.out.print("Admin mobile number: "); System.out.flush(); String phone = in.readLine();
            System.out.print("Admin name: "); System.out.flush(); String name = in.readLine();
            System.out.print("Password (at least 8 characters): "); System.out.flush();
            String password = System.console() != null ? new String(System.console().readPassword()) : in.readLine();
            try { System.out.println(api.saveAdmin(phone, name, password)); } catch (UserError e) { System.err.println(e.getMessage()); System.exit(1); }
            return;
        }
        // Free hosts have no command line, so the first admin can come from the settings. It never changes an existing admin.
        if (!env("ADMIN_PASSWORD", "").isEmpty() && db.tx(tx -> tx.number("SELECT count(*) FROM users WHERE role = 'admin'")) == 0) {
            try { System.out.println(api.saveAdmin(env("ADMIN_PHONE", ""), "Dairy admin", env("ADMIN_PASSWORD", ""))); } catch (UserError e) { System.err.println("Admin not created: " + e.getMessage()); }
        }
        int port = Integer.parseInt(env("PORT", "8080"));
        new Web(api, Path.of(env("WEB_DIR", "web")), "1".equals(env("TRUST_PROXY", "")), env("SITE_URL", "")).start(port);
        System.out.println("Website running at http://localhost:" + port);
    }
}
