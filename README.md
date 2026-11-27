# Laundry 706 — dorm washing machine booking

A Telegram bot and **Telegram Mini App** for booking the single washing machine in dorm room 706:
students pick a 1-hour slot, pay 50 UAH to a Monobank jar, and the payment is matched to the booking
automatically. The owner gets a notification for every booking and has an admin panel to close
slots, cancel bookings and ban users.

I built it as a pet project to solve a real problem: the machine can only run in the evenings on weekdays,
so the schedule, reminders about payment and the owner's routine all had to be automated.

<p>
  <img src="docs/booking.jpg" width="260" alt="Booking screen">
  &nbsp;
  <img src="docs/admin.jpg" width="260" alt="Admin panel">
</p>

## Features

**For students**
- Book through the Mini App (week calendar + slot grid) or through plain bot buttons when the Mini App is unavailable
- Schedule rules: weekdays **16:00–24:00**, weekends **08:00–24:00**, 1-hour slots, up to 7 days ahead
- Pay 50 UAH to a Monobank jar with a short booking code in the comment, and the booking turns *paid* automatically
- Unpaid bookings are released after 30 minutes, so nobody can hold a slot without paying
- Cancel at any time

**For the owner (admin)**
- Telegram notification for every new booking, payment, cancellation and expiry, with *Mark paid* / *Cancel* buttons
- Admin panel in the Mini App and admin commands in the bot: `/today`, `/week`, `/block`, `/blocks`, `/unblock`, `/users`, `/ban`, `/unban`
- Close a whole day or a single slot (repairs, inspections)
- Payments that cannot be matched (no code, wrong amount, double payment) are forwarded to the admin

## Architecture

```mermaid
flowchart LR
    U[Student in Telegram] -- chat --> TG[(Telegram Bot API)]
    U -- opens --> MA[Mini App on GitHub Pages<br/>HTML/CSS/JS]
    TG <-- long polling --> APP
    MA -- REST + signed initData --> CF[HTTPS tunnel<br/>ngrok / Cloudflare] --> APP
    MB[Monobank personal API] -- webhook: jar top-up --> CF
    subgraph APP[Spring Boot app on the owner's PC]
        BOT[LaundryBot] --> SVC[BookingService<br/>ScheduleService<br/>PaymentService]
        API[REST controllers] --> SVC
        SVC -- events after commit --> NOTIF[Notifier]
        NOTIF --> BOT
    end
    SVC --> DB[(PostgreSQL)]
```

Key design decisions:

| Problem | Solution |
| --- | --- |
| Two students tap the same slot at the same moment | A partial unique index `(booking_date, start_hour) WHERE status IN ('PENDING_PAYMENT','PAID')` makes the database the single source of truth. No race window in Java code |
| Mini App requests must be authenticated without passwords | Every API call carries Telegram `initData`, verified with HMAC-SHA256 against the bot token ([spec](https://core.telegram.org/bots/webapps#validating-data-received-via-the-mini-app)) |
| Accepting payments without a registered business (FOP) | Monobank **personal** API webhook on a jar: each booking gets a code like `LK7M2P` that the student puts in the payment comment. Codes skip look-alike characters (0/O, 1/I/L) |
| Monobank may resend a webhook | Every statement item id is stored, so a retry is never applied twice |
| Notifications must not fire for rolled-back changes | Domain events + `@TransactionalEventListener` (after commit) |
| Hosting on a home PC behind NAT | ngrok static domain (or Cloudflare quick tunnel). On start the app re-registers the Telegram menu button and the Monobank webhook with the current URL |
| Free ngrok shows a warning page to browsers | The Mini App page is deployed to **GitHub Pages** by a GitHub Actions workflow; the bot opens it with `?api=<tunnel>`, the page accepts only known tunnel hosts, and the API allows CORS only from the Pages origin |
| Bot must keep working if the tunnel is down | Full booking flow also works with inline buttons in the chat |

**Stack:** Java 21, Spring Boot 3.5 (Web, JDBC/`JdbcClient`, validation, scheduling), PostgreSQL + Flyway,
TelegramBots 6, vanilla JS Mini App (no build step), JUnit 5 + AssertJ.

## Project layout

```
src/main/java/com/vladio/laundry
├── bot/          Telegram bot, admin commands, notifications
├── config/       Typed configuration (@ConfigurationProperties records)
├── domain/       Booking, AppUser, SlotBlock, statuses
├── payment/      Monobank client, webhook controller, payment matching
├── repository/   SQL via Spring JdbcClient
├── security/     Telegram initData validation, API auth interceptor
├── service/      Schedule rules, booking lifecycle, admin operations
└── web/          REST API for the Mini App
src/main/resources
├── db/migration/ Flyway migrations
└── static/       Mini App (index.html, app.js, styles.css)
```

## Running locally

1. **Requirements:** Java 21+, Maven (or IntelliJ IDEA), PostgreSQL, and a tunnel for the Mini App:
   [ngrok](https://ngrok.com/) with a free static domain (`winget install ngrok.ngrok`, then
   `ngrok config add-authtoken <token>` and put the domain in `NGROK_DOMAIN`), or
   [cloudflared](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/downloads/) as a fallback.
2. Create the database: `CREATE DATABASE laundry_db;` (Flyway creates the tables on first start).
3. Copy `.env.example` to `.env` and fill in the bot token, DB password and your Telegram id in `ADMIN_IDS`.
4. Build: `mvn package`
5. Start:
   - **Bot + Mini App:** `.\scripts\start.ps1` opens the tunnel and starts the app with its URL
   - **Bot only:** `java -jar target/laundry-706.jar`

### Enabling automatic Monobank payments

1. Create a jar ("банка") in the Monobank app.
2. Get a personal token at <https://api.monobank.ua/> and put it in `MONO_TOKEN`.
3. Start the app, send `/mono_jars` to the bot as admin, and copy the jar id and link into `MONO_JAR_ID` and `MONO_JAR_URL`.
4. Restart. The webhook is registered automatically at `<PUBLIC_URL>/api/monobank/<MONO_WEBHOOK_SECRET>`.

### Hosting the Mini App page on GitHub Pages

1. In the repository go to **Settings → Pages → Build and deployment → Source: GitHub Actions**.
2. Run the *Deploy Mini App to GitHub Pages* workflow (it also runs on every push that changes `src/main/resources/static`).
3. Set `FRONTEND_URL=https://<user>.github.io/<repo>` in `.env` and restart the bot.

Without a token everything still works: the admin confirms payments with one tap in the notification.

## Tests

```
mvn test
```

Unit tests cover the schedule rules (weekday/weekend hours, booking window, late-booking grace period),
Telegram `initData` signature validation (valid, forged, tampered, stale), and payment-code generation and matching.

## License

MIT
