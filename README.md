# Digital Legacy Platform

Families create, publish and share online obituaries and memorial pages.
Kong, Spring Boot, React, PostgreSQL, S3-compatible storage, Auth0 and M-Pesa.

## Run it

1. Set up Auth0: [docs/AUTH0.md](docs/AUTH0.md).
2. `cp .env.example .env` and fill it in.
3. `docker compose up --build`
4. Open http://localhost:8000

With `PAYMENTS_PROVIDER=mock` every payment succeeds (numbers ending in 000 fail).

## Develop

    cd services/core && mvn verify          # needs PostgreSQL (DB_URL, DB_USER, DB_PASSWORD)
    cd frontend && npm install && npm run dev

## Layout

| Path | What |
|---|---|
| `services/core/` | API and public memorial pages |
| `services/notification/` | Sends queued email |
| `frontend/shell/` | Sign-in and navigation |
| `frontend/family/` | Family micro-frontend |
| `frontend/admin/` | Admin micro-frontend |
| `frontend/shared/` | API client, types, styles |
| `infra/` | Kong and Prometheus configuration |
| `docs/` | [Design](docs/DESIGN.md), [Auth0](docs/AUTH0.md), [status and gaps](docs/STATUS.md) |
