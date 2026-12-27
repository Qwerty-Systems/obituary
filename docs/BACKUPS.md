# Backups

Start: `docker compose -f compose.yml -f compose.backup.yml up -d`
Check: `docker compose -f compose.yml -f compose.backup.yml logs backup-db backup-media`

Copy `./backups` to another machine or provider every day. A copy on the same disk does not survive disk loss.

## Restore (try this on a test server first)

1. Stop the app: `docker compose stop api notification`
2. Database: copy the dump into the container, then restore it.
   `docker compose cp backups/db/<file>.dump postgres:/tmp/r.dump`
   `docker compose exec postgres pg_restore -U legacy -d legacy --clean --if-exists /tmp/r.dump`
3. Media: copy `backups/media` back into the bucket with `rclone copy`, using the settings in `compose.backup.yml`.
4. Start the app again.

Backups keep deleted files. Allow for that when handling a deletion request.
