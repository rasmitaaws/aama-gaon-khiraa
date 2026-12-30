package com.freshmilk.dairy;

import java.sql.SQLException;
import java.util.*;

/** What a signed-in farmer can see. Farmers cannot change anything. */
class Farmer {
    static Object supply(Dairy d, long farmer) throws SQLException {
        var tx = d.tx; var out = new LinkedHashMap<String, Object>();
        out.put("farmer", tx.one("SELECT id, id code, name, village, phone FROM farmers WHERE id = ?", farmer));
        out.put("chart", tx.one(Dairy.CHART));
        out.put("limits", Map.of("fat", d.set.get("minFat"), "snf", d.set.get("minSnf"), "temp", d.set.get("maxTemp")));
        out.put("month", tx.one("SELECT COALESCE(sum(litres), 0) litres, COALESCE(round(sum(fat * litres) / sum(litres), 2), 0) fat, COALESCE(round(sum(snf * litres) / sum(litres), 2), 0) snf FROM milk WHERE farmer_id = ? AND accepted AND day >= ?::date", farmer, d.today.withDayOfMonth(1).toString()));
        out.put("due", tx.number("SELECT COALESCE((SELECT sum(amount) FROM milk WHERE farmer_id = ? AND accepted AND bill_id IS NULL), 0) + COALESCE((SELECT sum(amount) FROM bills WHERE farmer_id = ? AND status = 'due'), 0)", farmer, farmer));
        out.put("milk", tx.list("SELECT id, day date, shift, at_time \"time\", litres, fat, snf, temp, accepted, voided, rate, amount FROM milk WHERE farmer_id = ? AND NOT voided ORDER BY day DESC, id DESC LIMIT 60", farmer));
        out.put("bills", tx.list("SELECT id, id no, from_day \"from\", to_day \"to\", litres, fat, snf, amount, deduction, reason, status, method, ref, paid_on \"paidOn\" FROM bills WHERE farmer_id = ? ORDER BY id DESC LIMIT 24", farmer));
        return out;
    }
}
