package com.freshmilk.dairy;

import java.math.*;
import java.time.LocalDate;
import java.util.*;

/** Reads and checks what a person typed. */
public record In(Map<String, Object> data) {
    public static UserError fail(String m) { return new UserError(m); }
    public Object raw(String k) { return data.get(k); }
    public String str(String k) { Object v = data.get(k); return v == null ? "" : v.toString().trim(); }
    public boolean has(String k) { return !str(k).isEmpty(); }
    public boolean yes(String k) { return List.of("true", "on", "1").contains(str(k)); }

    public String text(String k, String label, int max) { return text(k, label, max, true); }
    public String text(String k, String label, int max, boolean need) {
        String v = str(k).replaceAll("\\p{Cntrl}", " ");
        if (need && v.isEmpty()) throw fail("Enter " + label + ".");
        if (v.length() > max) throw fail("Keep " + label + " under " + max + " characters.");
        return v;
    }
    public BigDecimal num(String k, String label, double min, double max) { return check(str(k), label, min, max); }
    public BigDecimal numOr0(String k, String label, double min, double max) { return check(has(k) ? str(k) : "0", label, min, max); }
    private static BigDecimal check(String v, String label, double min, double max) {
        if (v.isEmpty()) throw fail("Enter " + label + ".");
        try {
            if (v.length() > 20) throw new NumberFormatException();
            BigDecimal n = new BigDecimal(v).setScale(3, RoundingMode.HALF_UP);
            if (n.doubleValue() >= min && n.doubleValue() <= max) return n;
        } catch (NumberFormatException ignored) { }
        throw fail("Enter " + label + " between " + plain(min) + " and " + plain(max) + ".");
    }
    public int whole(String k, String label, int min, int max) {
        BigDecimal n = num(k, label, min, max);
        try { return n.intValueExact(); } catch (ArithmeticException e) { throw fail("Enter " + label + " as a whole number."); }
    }
    public int paise(String k, String label, double min, double maxRupees) { return numOr0Min(k, label, min, maxRupees).movePointRight(2).setScale(0, RoundingMode.HALF_UP).intValue(); }
    private BigDecimal numOr0Min(String k, String label, double min, double max) { return min > 0 ? num(k, label, min, max) : numOr0(k, label, min, max); }
    public LocalDate date(String k, String label) {
        try { return LocalDate.parse(str(k)); } catch (java.time.DateTimeException e) { throw fail("Choose " + label + "."); }
    }
    public long id(String k, String what) { return id(raw(k), what); }
    public static long id(Object v, String what) {
        try { return v instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(v).trim()); } catch (NumberFormatException e) { throw gone(what); }
    }
    public List<Object> many(String k) { Object v = data.get(k); return v == null ? List.of() : v instanceof List<?> l ? new ArrayList<>(l) : List.of(v); }
    public String pick(String k, String... options) { String v = str(k); return Arrays.asList(options).contains(v) ? v : options[0]; }
    public static UserError gone(String what) { return fail(what + " not found. Refresh the page and try again."); }

    public static String phone(String v) {
        v = v == null ? "" : v.replaceAll("\\D", "").replaceFirst("^(91|0)(?=\\d{10}$)", "");
        if (!v.matches("[6-9]\\d{9}")) throw fail("Enter a 10-digit Indian mobile number.");
        return v;
    }
    static String plain(double d) { return BigDecimal.valueOf(d).stripTrailingZeros().toPlainString(); }
    static String plain(Object n) { return new BigDecimal(n.toString()).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString(); }
    static String rupees(long paise) { return "₹" + BigDecimal.valueOf(Math.max(0, paise), 2).stripTrailingZeros().toPlainString(); }
}
