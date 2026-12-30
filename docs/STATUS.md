# Status and gaps (22 Dec 2026)

## Built
UC01 to UC09 have a first implementation: accounts (Auth0), memorials and templates,
media, publication, M-Pesa payments, public pages with QR and sharing, tributes and
moderation, archive and export, administration. Kong and Docker Compose run the stack.
CI runs backend tests, the web build and a smoke test through Kong.

## Not verified
- Login against a real Auth0 tenant (CI uses a placeholder domain).
- M-Pesa against Safaricom and Paystack against a live account (CI uses mock/configured providers).
- No front-end tests and no browser end-to-end tests.

## Gaps to close before launch
- Uploads are scanned by ClamAV and photos are resized. Videos are converted asynchronously to H.264/AAC MP4;
  originals are retained, both files count toward storage, and a failed conversion leaves the original available.
- The media service is not split out yet.
- Public tribute forms use a session-backed arithmetic challenge and honeypot; Kong and the app still need TLS and a production host.
- 40 of the 66 notification catalogue events currently have application triggers; 26 remain unwired, including Auth0-owned identity events. Four URS messages (018, 036–038) were not readable in extracted PDF text and remain placeholders.
- SMS is queued separately through the notification service; configure and verify Onfon credentials before enabling delivery. Delivery receipts are not supported.
- Expired content is purged after the admin-configured retention period (365 days by default). Confirm retention settings, backups, and legal requirements before production use.
- Notification service is split out but still shares the core database (`notifications` table).
- No MFA for administrators on Auth0 Free.
- Optional database/media backup services are configured for Compose in `compose.backup.yml`; they have not been run or restore-tested. Production Swarm still needs its own scheduled backup job, off-host copies, and a restore drill.
- Package prices and limits are placeholders.
- One React app, not micro-frontends (see DESIGN.md).

## Requirements completion changes
- Added configurable content retention and reviewed archive restoration.
- Added selected-media exports constrained by package limits and prorated same-kind upgrade credits.
- Added individual media moderation, date-bounded reports, and admin-editable notification templates/channels.
- See [REQUIREMENTS.md](./REQUIREMENTS.md) for the updated checklist and remaining verification limits.
