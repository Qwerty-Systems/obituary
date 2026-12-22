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

    cd backend && mvn verify          # needs PostgreSQL (DB_URL, DB_USER, DB_PASSWORD)
    cd web && npm install && npm run dev

## Layout

| Path | What |
|---|---|
| `backend/` | API and public memorial pages |
| `web/` | Family and admin app |
| `deploy/kong/` | Gateway configuration |
| `docs/` | [Design](docs/DESIGN.md), [Auth0](docs/AUTH0.md), [status and gaps](docs/STATUS.md) |
