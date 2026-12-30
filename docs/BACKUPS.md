# Backups

The backup services are opt-in and do not start with the application. For the local
stack, start them explicitly:

```powershell
docker compose -f compose.local.yml -f compose.backup.yml --profile backups up -d backup-db backup-media
```

These backup containers are for Compose deployments where the database and S3
endpoint are reachable as Compose services. Override their targets with
`BACKUP_PGHOST`, `BACKUP_PGUSER`, `BACKUP_PGDATABASE`, `BACKUP_DB_PASSWORD`,
`BACKUP_MEDIA_ENDPOINT`, `BACKUP_MEDIA_ACCESS_KEY`, `BACKUP_MEDIA_SECRET_KEY`,
and `BACKUP_MEDIA_BUCKET` as appropriate.

The production Swarm stack does not yet include a backup job. Configure a
Swarm-accessible scheduled backup with the dedicated app database role and
bucket credentials before production; do not assume the Compose profile backs
up a Swarm deployment.

Check local Compose backups with:
`docker compose -f compose.local.yml -f compose.backup.yml logs backup-db backup-media`

Copy `./backups` to another machine or provider every day. A copy on the same disk does not survive disk loss.

## Restore (test this on an isolated server before relying on it)

1. Stop the app against the database being restored.
2. Restore the selected database dump to a clean test database with `pg_restore`.
   Do not use `--clean` against a live database unless a full replacement is intended.
3. Copy the media backup to the matching bucket with `rclone copy`, using the
   endpoint and credentials configured for that environment.
4. Start the app against the restored database and bucket; verify login, memorial
   pages, and media downloads before switching traffic.

The database job retains 14 days of daily dumps. The media job uses additive
`rclone copy`, so deleted objects remain in the backup and media retention requires
separate storage management. Copy backups off the host and periodically perform
a restore drill; local backups alone do not protect against host or disk loss.

Backups keep deleted files. Allow for that when handling a deletion request.
