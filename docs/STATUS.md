# Status and gaps (22 Dec 2026)

## Built
UC01 to UC09 have a first implementation: accounts (Auth0), memorials and templates,
media, publication, M-Pesa payments, public pages with QR and sharing, tributes and
moderation, archive and export, administration. Kong and Docker Compose run the stack.
CI runs backend tests, the web build and a smoke test through Kong.

## Not verified
- Login against a real Auth0 tenant (CI uses a placeholder domain).
- M-Pesa against Safaricom (CI uses the mock provider).
- No front-end tests and no browser end-to-end tests.

## Gaps to close before launch
- Uploads are scanned by ClamAV and photos are resized. Videos are not transcoded.
- The media service is not split out yet.
- Public tribute forms use a session-backed arithmetic challenge and honeypot; Kong and the app still need TLS and a production host.
- SMS: not sent by the platform (sharing opens the user's own app). Email defaults to log mode.
- No delivery receipts for notifications.
- Retention: reminders only; no deletion workflow.
- Notification service is split out but still shares the core database (`notifications` table).
- No MFA for administrators on Auth0 Free.
- Backups and restore are not set up.
- Package prices and limits are placeholders.
- One React app, not micro-frontends (see DESIGN.md).
