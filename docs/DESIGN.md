# Design decisions (22 Dec 2026)

Replaces the earlier "Kong + Spring Boot + micro-frontends" sketch.

## Shape

    Browser
      |
    Kong 3.9, DB-less  (TLS, routing, rate limits, body size, correlation id)
      |-- /api, /m, /callbacks --> Spring Boot modular monolith --> PostgreSQL
      |                                      |--> S3-compatible storage (SeaweedFS)
      |                                      |--> M-Pesa Daraja, SMTP
      '-- /  --------------------> React app (static files)

    Auth0 (Free) issues tokens. Spring Boot verifies them.

## Choices

| Topic | Choice | Why |
|---|---|---|
| Backend | Java 21, Spring Boot 4.2, one deployable | Publish, pay and activate share one transaction. Small team. |
| Data access | JdbcClient and Flyway | Explicit SQL, little magic. |
| Front end | One React + TypeScript app (family and admin, admin lazy-loaded) | Micro-frontends add builds and deploys with no current benefit. |
| Public memorial pages | Server-rendered by Spring (`/m/{slug}`) | Link previews (FR041) need HTML meta tags, and pages must load fast on phones. |
| Identity | Auth0 Universal Login, API with RS256 access tokens | No passwords stored here. |
| Token checks | In Spring, not in Kong | Kong's OIDC plugin is paid; its OSS `jwt` plugin needs a pinned key. Spring follows Auth0 key rotation. |
| Authorisation | Roles and memorial ownership in our database | Auth0 Free has no role management, and ownership is per object anyway. |
| Kong | DB-less, one YAML file in git | No second database; config is reviewable. |
| Queue and cache | A Postgres outbox; no Redis | Nothing needs Redis at this size. |
| Payments | Daraja STK push behind an interface; `mock` for development | Charge at publication; drafting is free. |
| Uploads | Through the API, stored in S3 or on local disk | Simpler than presigned URLs for a first release. |

## What Auth0 Free means

- Contact verification (UC01 BR004) is by **email**. SMS OTP needs a paid SMS provider behind Auth0.
- **No MFA** on the Free plan. Administrator accounts should get it before launch (paid plan).
- One tenant and 1 day of log retention. The app keeps its own audit trail.

## Answers to open points in the URS (change if the client disagrees)

- Payment is taken at publication (R1).
- Visibility: `PUBLIC`, `LINK_ONLY`, `RESTRICTED` (access code) (R2).
- Published or expired memorials can be archived; preservation is a separate field (R3).
- National ID is not collected (R5).
- Contributors can edit content and media; only the owner publishes, pays and archives (R11).
- Expiry hides a memorial and never deletes it.

## Caveats

- Kong has slowed open-source image releases after 3.9. Keeping routing in one declarative
  file makes another gateway an easy swap.
- Package prices and limits seeded in the database are placeholders.
