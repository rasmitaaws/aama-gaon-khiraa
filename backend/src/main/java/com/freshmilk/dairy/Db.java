package com.freshmilk.dairy;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

/** A small connection pool. Each request runs in one transaction that is saved in full or not at all. */
public class Db {
    static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();
    private static final java.lang.reflect.Type ROW = new TypeToken<LinkedHashMap<String, Object>>() {}.getType();

    public interface Opener { Connection open() throws SQLException; }
    public interface Work<T> { T run(Tx tx) throws SQLException; }

    private final Opener opener;
    private final BlockingQueue<Optional<Connection>> pool = new LinkedBlockingQueue<>();

    public Db(Opener opener, int size) {
        this.opener = opener;
        for (int i = 0; i < size; i++) pool.add(Optional.empty());
    }

    public <T> T tx(Work<T> work) {
        Optional<Connection> slot;
        try { slot = pool.poll(20, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        if (slot == null) throw new IllegalStateException("The database is too busy");
        Connection c = slot.orElse(null);
        boolean healthy = false;
        try {
            if (c != null && !c.isValid(2)) { close(c); c = null; }
            if (c == null) { c = opener.open(); c.setAutoCommit(false); }
            try {
                T out = work.run(new Tx(c));
                c.commit(); healthy = true;
                return out;
            } catch (UserError e) { c.rollback(); healthy = true; throw e; }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        } finally {
            if (!healthy) { close(c); c = null; }
            pool.add(Optional.ofNullable(c));
        }
    }
    private static void close(Connection c) { try { if (c != null) c.close(); } catch (SQLException ignored) { } }

    public record Tx(Connection c) {
        private PreparedStatement prepare(String sql, Object... args) throws SQLException {
            PreparedStatement s = c.prepareStatement(sql);
            for (int i = 0; i < args.length; i++) s.setObject(i + 1, args[i]);
            return s;
        }
        /** Runs a SELECT. PostgreSQL turns each row into JSON, so names come from the column aliases. */
        public List<Map<String, Object>> list(String sql, Object... args) throws SQLException {
            try (PreparedStatement s = prepare("SELECT to_json(t)::text FROM (" + sql + ") t", args); ResultSet r = s.executeQuery()) {
                List<Map<String, Object>> out = new ArrayList<>();
                while (r.next()) out.add(GSON.fromJson(r.getString(1), ROW));
                return out;
            }
        }
        public Map<String, Object> one(String sql, Object... args) throws SQLException { var l = list(sql, args); return l.isEmpty() ? null : l.get(0); }
        public Object value(String sql, Object... args) throws SQLException { var r = one(sql, args); return r == null ? null : r.values().iterator().next(); }
        public long number(String sql, Object... args) throws SQLException { return ((Number) value(sql, args)).longValue(); }
        /** INSERT, UPDATE or DELETE. Returns how many rows changed. */
        public int run(String sql, Object... args) throws SQLException { try (PreparedStatement s = prepare(sql, args)) { return s.executeUpdate(); } }
    }
}
