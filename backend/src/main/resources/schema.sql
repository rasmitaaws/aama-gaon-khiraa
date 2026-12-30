-- Sree Jagannath Fresh Milk database (PostgreSQL 14 or newer). Runs safely at every start.
-- Money is in paise. Days are India dates.
CREATE TABLE IF NOT EXISTS settings (
  id int PRIMARY KEY CHECK (id = 1), ordering_open boolean NOT NULL DEFAULT false,
  daily_limit numeric(8,2) NOT NULL DEFAULT 200, paneer_limit numeric(8,2) NOT NULL DEFAULT 15, tank_litres numeric(8,2) NOT NULL DEFAULT 1000,
  cutoff_hour int NOT NULL DEFAULT 18, slot text NOT NULL DEFAULT '', phone text NOT NULL DEFAULT '', upi text NOT NULL DEFAULT '', fssai text NOT NULL DEFAULT '',
  min_fat numeric(5,2) NOT NULL DEFAULT 0, min_snf numeric(5,2) NOT NULL DEFAULT 0, max_temp numeric(5,2) NOT NULL DEFAULT 0,
  base_rate int NOT NULL DEFAULT 0, base_fat numeric(5,2) NOT NULL DEFAULT 4, base_snf numeric(5,2) NOT NULL DEFAULT 8.5, fat_step int NOT NULL DEFAULT 50, snf_step int NOT NULL DEFAULT 25, collector_rate int NOT NULL DEFAULT 0,
  milk_note text NOT NULL DEFAULT 'This is chilled raw milk. Boil it before drinking.', locked_through date
);
CREATE TABLE IF NOT EXISTS products (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, name text NOT NULL, kind text NOT NULL CHECK (kind IN ('milk','paneer')), size numeric(8,3) NOT NULL, price int NOT NULL, active boolean NOT NULL);
CREATE TABLE IF NOT EXISTS areas (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, name text NOT NULL, stop text NOT NULL DEFAULT '', stop_time text NOT NULL DEFAULT '', active boolean NOT NULL DEFAULT true);
CREATE TABLE IF NOT EXISTS farmers (id int PRIMARY KEY, name text NOT NULL, village text NOT NULL, phone text NOT NULL DEFAULT '', pay_to text NOT NULL DEFAULT '', active boolean NOT NULL DEFAULT true, joined date NOT NULL);
CREATE TABLE IF NOT EXISTS users (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, role text NOT NULL CHECK (role IN ('admin','staff','customer','farmer')), name text NOT NULL, phone text NOT NULL UNIQUE,
  type text, address text, landmark text, area_id bigint REFERENCES areas, mode text, farmer_id int UNIQUE REFERENCES farmers,
  active boolean NOT NULL DEFAULT true, pause_from date, pause_to date, joined date NOT NULL, pw_salt text, pw_hash text
);
CREATE TABLE IF NOT EXISTS sessions (token_hash text PRIMARY KEY, user_id bigint NOT NULL REFERENCES users, expires timestamptz NOT NULL);
CREATE TABLE IF NOT EXISTS skips (user_id bigint REFERENCES users, day date, PRIMARY KEY (user_id, day));
CREATE TABLE IF NOT EXISTS subs (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, user_id bigint NOT NULL REFERENCES users, product_id bigint NOT NULL REFERENCES products, qty int NOT NULL CHECK (qty > 0), pattern text NOT NULL, days int[] NOT NULL DEFAULT '{}', start_on date NOT NULL, active boolean NOT NULL DEFAULT true);
CREATE TABLE IF NOT EXISTS orders (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, user_id bigint NOT NULL REFERENCES users, day date NOT NULL, kind text NOT NULL, status text NOT NULL CHECK (status IN ('scheduled','held','delivered','missed','cancelled')), litres numeric(10,3) NOT NULL, kg numeric(10,3) NOT NULL, amount int NOT NULL);
CREATE UNIQUE INDEX IF NOT EXISTS one_plan_order_a_day ON orders (user_id, day) WHERE kind = 'plan';
CREATE INDEX IF NOT EXISTS orders_day ON orders (day);
CREATE INDEX IF NOT EXISTS orders_user ON orders (user_id, day);
CREATE TABLE IF NOT EXISTS order_items (order_id bigint NOT NULL REFERENCES orders, product_id bigint NOT NULL REFERENCES products, name text NOT NULL, kind text NOT NULL, size numeric(8,3) NOT NULL, qty int NOT NULL, price int NOT NULL);
CREATE INDEX IF NOT EXISTS items_order ON order_items (order_id);
CREATE TABLE IF NOT EXISTS payments (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, user_id bigint NOT NULL REFERENCES users, amount int NOT NULL, method text NOT NULL, ref text NOT NULL DEFAULT '', status text NOT NULL CHECK (status IN ('pending','confirmed','rejected')), at timestamptz NOT NULL);
CREATE INDEX IF NOT EXISTS payments_user ON payments (user_id);
CREATE UNIQUE INDEX IF NOT EXISTS upi_ref_once ON payments (lower(ref)) WHERE method = 'UPI' AND ref <> '' AND status <> 'rejected';
CREATE TABLE IF NOT EXISTS bills (id int PRIMARY KEY, farmer_id int NOT NULL REFERENCES farmers, from_day date NOT NULL, to_day date NOT NULL, litres numeric(10,2) NOT NULL, fat numeric(5,2) NOT NULL, snf numeric(5,2) NOT NULL, amount int NOT NULL, deduction int NOT NULL DEFAULT 0, reason text NOT NULL DEFAULT '', status text NOT NULL DEFAULT 'due' CHECK (status IN ('due','paid')), method text NOT NULL DEFAULT '', ref text NOT NULL DEFAULT '', paid_on date);
CREATE INDEX IF NOT EXISTS bills_farmer ON bills (farmer_id);
-- What the dairy has paid a milk collector. Each milk entry is paid for once.
CREATE TABLE IF NOT EXISTS commissions (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, collector_id bigint NOT NULL REFERENCES users, from_day date NOT NULL, to_day date NOT NULL, litres numeric(10,2) NOT NULL, amount int NOT NULL, method text NOT NULL, ref text NOT NULL DEFAULT '', paid_on date NOT NULL);
CREATE TABLE IF NOT EXISTS milk (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, farmer_id int NOT NULL REFERENCES farmers, day date NOT NULL, shift text NOT NULL, at_time text NOT NULL, litres numeric(8,2) NOT NULL, fat numeric(5,2) NOT NULL, snf numeric(5,2) NOT NULL, temp numeric(5,2) NOT NULL, accepted boolean NOT NULL, voided boolean NOT NULL DEFAULT false, rate int NOT NULL, amount int NOT NULL, bill_id int REFERENCES bills, collector_id bigint REFERENCES users, commission int NOT NULL DEFAULT 0, commission_id bigint REFERENCES commissions);
CREATE UNIQUE INDEX IF NOT EXISTS one_entry_a_shift ON milk (farmer_id, day, shift) WHERE accepted;
CREATE INDEX IF NOT EXISTS milk_day ON milk (day);
CREATE INDEX IF NOT EXISTS milk_farmer ON milk (farmer_id, day);
CREATE INDEX IF NOT EXISTS milk_unbilled ON milk (day) WHERE accepted AND bill_id IS NULL;
CREATE INDEX IF NOT EXISTS milk_commission ON milk (collector_id) WHERE accepted AND commission_id IS NULL;
CREATE TABLE IF NOT EXISTS dispatches (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, day date NOT NULL, at_time text NOT NULL, area text NOT NULL, litres numeric(8,2) NOT NULL, temp numeric(5,2) NOT NULL, returned numeric(8,2) NOT NULL DEFAULT 0);

-- What subscriptions ask for between two days. away = skipped or paused.
CREATE OR REPLACE FUNCTION plan_lines(d1 date, d2 date) RETURNS TABLE (day date, user_id bigint, product_id bigint, name text, kind text, size numeric, price int, qty int, away boolean) LANGUAGE sql STABLE AS $$
  SELECT g.d::date, s.user_id, p.id, p.name, p.kind, p.size, p.price, s.qty,
    COALESCE(g.d::date BETWEEN u.pause_from AND u.pause_to, false) OR EXISTS (SELECT 1 FROM skips k WHERE k.user_id = u.id AND k.day = g.d::date)
  FROM generate_series(d1::timestamp, d2::timestamp, interval '1 day') g(d)
  JOIN subs s ON s.active AND s.start_on <= g.d::date
  JOIN products p ON p.id = s.product_id AND p.active
  JOIN users u ON u.id = s.user_id AND u.active
  WHERE CASE s.pattern WHEN 'daily' THEN true WHEN 'alternate' THEN (g.d::date - s.start_on) % 2 = 0 ELSE extract(dow FROM g.d)::int = ANY (s.days) END
$$;
-- Prepaid wallet: money received, less every order on its way or delivered.
CREATE OR REPLACE FUNCTION wallet(uid bigint) RETURNS bigint LANGUAGE sql STABLE AS $$
  SELECT COALESCE((SELECT sum(amount) FROM payments WHERE user_id = uid AND status = 'confirmed'), 0) - COALESCE((SELECT sum(amount) FROM orders WHERE user_id = uid AND status IN ('scheduled','delivered')), 0)
$$;
-- Litres of milk and kg of paneer asked for on each day, firm and planned.
CREATE OR REPLACE FUNCTION day_loads(d1 date, d2 date, locked date) RETURNS TABLE (day date, litres numeric, kg numeric) LANGUAGE sql STABLE AS $$
  SELECT x.day, sum(x.l), sum(x.k) FROM (
    SELECT o.day, o.litres l, o.kg k FROM orders o WHERE o.day BETWEEN d1 AND d2 AND o.status NOT IN ('cancelled','held')
    UNION ALL SELECT p.day, CASE WHEN p.kind = 'milk' THEN p.size * p.qty ELSE 0 END, CASE WHEN p.kind = 'paneer' THEN p.size * p.qty ELSE 0 END FROM plan_lines(GREATEST(d1, locked + 1), d2) p WHERE NOT p.away
  ) x GROUP BY x.day
$$;
CREATE OR REPLACE FUNCTION in_tank() RETURNS numeric LANGUAGE sql STABLE AS $$
  SELECT COALESCE((SELECT sum(litres) FROM milk WHERE accepted), 0) - COALESCE((SELECT sum(litres - returned) FROM dispatches), 0)
$$;

-- First start only. Milk sells at 70 rupees a litre. The farmer price and the collector commission are private, so they are set only in Setup. Paneer stays off sale until it has a price.
WITH first AS (INSERT INTO settings (id) VALUES (1) ON CONFLICT DO NOTHING RETURNING id),
  a AS (INSERT INTO areas (name, stop) SELECT v.* FROM first, (VALUES ('Bhubaneswar', ''), ('Trident Galaxy 1', 'At the society'), ('Trident Galaxy 2', 'At the society'), ('Trident Galaxy 3', 'At the society')) v(name, stop))
INSERT INTO products (name, kind, size, price, active) SELECT v.* FROM first, (VALUES ('Village milk, 500 ml','milk',0.5,3500,true), ('Village milk, 1 litre','milk',1,7000,true), ('Paneer, 200 g','paneer',0.2,0,false), ('Paneer, 500 g','paneer',0.5,0,false)) v(name, kind, size, price, active);
