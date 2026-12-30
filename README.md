# Sree Jagannath Fresh Milk

Open-source dairy system for village milk: night collection from farmers, quality-based prices and bills, and prepaid milk and paneer subscriptions delivered in Bhubaneswar by the **Aama Gaon Khira** milk ATM tanker.

- **Backend:** Java 21, using the web server built into Java
- **Database:** PostgreSQL (open source)
- **Screens:** React
- **Licence:** MIT

| Who | Where | What they do |
| --- | --- | --- |
| Customer | Phone app | Scan the QR code, install, register, subscribe or unsubscribe, skip days, top up the wallet |
| Farmer | Phone app | See each night's milk, fat, SNF, price, bills and payments |
| Collection centre | Website | Enter milk coming in and going out, and nothing else |
| Admin | Website | Deliveries, customers, wallets, farmers, bills, prices, areas, QR poster and staff logins |

In an ordinary browser, customers and farmers see only the information page and how to install the app. This check runs on the phone, so it guides people to the app. It is not a security lock. Each person's records are protected by the login.

## Run it on your computer

Install [Docker Desktop](https://www.docker.com/products/docker-desktop/) and open it. Then double-click `run-local.bat` on Windows, or run `./run-local.sh` on Mac and Linux. The full steps are in [docs/run-locally.md](docs/run-locally.md).

## Start it without Docker

You need Java 21, Maven, Node.js 22 and PostgreSQL 14 or newer, with an empty database named `dairy` owned by a user named `dairy`.

```
cd frontend && npm install && npm run build && cd ..
cd backend && mvn package -Dmaven.test.skip=true && cd ..
export DB_PASSWORD=your-password WEB_DIR=frontend/dist
java -jar backend/target/dairy.jar create-admin
java -jar backend/target/dairy.jar
```

The tables are made at the first start.

## Before you open to customers

1. In **Setup**, check every price. Milk sells at ₹70 a litre. Set the **base rate** for farmers and the **collector commission** yourself, because they are private and not in this code. Watch **average price a litre** under Farmers and adjust the base rate. Paneer stays off sale until you set its price.
2. Set the quality limits, daily limits, phone number, UPI ID and FSSAI number.
3. Set the milk ATM times. Trident Galaxy 1, 2 and 3 are already added without times.
4. Add a **collection centre login** for each person who enters milk.
5. In **Farmers**, paste your farmer list from Excel.
6. Tick **Customers can order now**.
7. When the website is at its final address, print the **QR poster**.

## Free pilot with Netlify, Render and Neon

Netlify cannot run Java, so it hosts the screens and passes `/api` on to Render. Render runs the Java backend. Neon keeps the PostgreSQL database.

1. **GitHub:** put this project in a private repository.
2. **Neon:** make a project in Singapore and copy its connection string.
3. **Render:** choose New, then Blueprint, and pick the repository. Fill in `DATABASE_URL` (from Neon), `ADMIN_PHONE`, `ADMIN_PASSWORD` (8 characters or more) and `SITE_URL` (the Netlify address; use a temporary value until step 5). Copy the address Render gives you.
4. **Netlify:** import the same repository. Add the variable `API_URL` with the Render address, then deploy.
5. **Render:** set `SITE_URL` to the real Netlify address and let it restart.

Open the Netlify address and sign in with the admin number. Then remove `ADMIN_PASSWORD` from Render, because it is needed only once.

- Render's free service sleeps after 15 quiet minutes, so the first visit is slow. Move to a paid plan before real customers use it.
- `PILOT=1` shows "Testing only" on every page. At launch, remove it and use a **new empty Neon database**, so that no test records remain.
- Leave `CENTRE_IPS` empty in this setup.

The week-by-week tests are in [docs/pilot-plan.md](docs/pilot-plan.md).

## Put it on the internet

Use HTTPS. Phones install the app only from an HTTPS address. Put a proxy such as Caddy in front of port 8080 and set `TRUST_PROXY=1`. The proxy must pass on `Host` and set `X-Forwarded-For` and `X-Forwarded-Proto`.

| Setting | Meaning | Default |
| --- | --- | --- |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Database | local `dairy` |
| `PORT` | Port | 8080 |
| `WEB_DIR` | Folder with the built screens | `web` |
| `TRUST_PROXY` | `1` behind an HTTPS proxy | off |
| `CENTRE_IPS` | Addresses the collection centre login works from. Useful only if the centre has a fixed internet address | anywhere |

## Back up every day

```
docker compose exec -T db pg_dump -U dairy -Fc dairy > dairy.dump
```

Keep the copy on another computer. It holds personal records, so never upload it to GitHub.

## How money and days work

- After the order deadline, tomorrow's subscriptions become orders and are paid from the wallet. If the wallet is short, the order is held.
- A missed or cancelled order goes back to the wallet by itself.
- UPI payments are checked by hand: the customer sends the reference and the admin confirms it. The system never moves money.
- Farmer price = base rate + (fat − base fat) × 10 × fat step + (SNF − base SNF) × 10 × SNF step. Every entry keeps the rate it was recorded with.
- The collector earns the commission on accepted milk recorded with their login. The admin can also choose the collector. Each entry is paid for once.

## Known limits

- No SMS, so mobile numbers are not verified and the admin replaces lost passwords.
- No online payment gateway.
- English only, apart from the tanker's name.
- The app installs from the website, not from the Play Store or App Store.

## For developers

| Folder | What is in it |
| --- | --- |
| `backend/src/main/java` | `Dairy` shared rules, `Customer`, `Farmer`, `Admin`, `Auth`, `Api`, `Web` |
| `backend/src/main/resources/schema.sql` | Tables and the planning functions |
| `frontend/src` | React screens |
| `frontend/demo` | Browser copy of the rules, for the demo only. Change it together with the Java rules |

Tests need a PostgreSQL database with "test" in its name. **They wipe it.**

```
cd backend && mvn package
export TEST_DB_URL=jdbc:postgresql://localhost:5432/dairy_test DB_PASSWORD=your-password
java -cp "target/classes:target/test-classes:target/lib/*" com.freshmilk.dairy.DairyTest
```

For the demo without a backend: `cd frontend && npm run demo`, then open `dist-demo` through any web server.

The code is under the MIT licence. The dairy's names and logo are not. Replace them if you use this for another dairy.
