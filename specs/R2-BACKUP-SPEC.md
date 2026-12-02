# Nightly encrypted backup to Cloudflare R2
Create NEW files only: `scripts/backup-r2.mjs` and `deploy/once/030-backup-timer.sh`. Node 22, no npm packages (use node:crypto, fetch).

## scripts/backup-r2.mjs
- Reads ../.env like scripts/run-once.mjs does. Needs R2_ACCOUNT_ID, R2_KEY_ID, R2_SECRET, R2_BUCKET; if any is missing, log "backup: R2 not configured" via logEvent from ../src/db.js and exit 0.
- Builds a tar.gz in /tmp (use `tar` via child_process) of ~/xcoder/data/hub.db (copy it first with `sqlite3 .backup` if available, else plain copy), ~/xcoder/data/playbook.md, ~/xcoder/mem/ and ~/xcoder/.env.
- Encrypts it with AES-256-GCM. Key = sha256 of (R2_SECRET + ':xcoder-backup'). File layout: 12-byte iv + 16-byte tag + ciphertext.
- Uploads it with an S3 SigV4 PUT to https://<R2_ACCOUNT_ID>.r2.cloudflarestorage.com/<R2_BUCKET>/xcoder-<YYYY-MM-DD>.bin (region 'auto', service 's3'). Write the SigV4 signing yourself, correctly (canonical request, string to sign, signing key chain, x-amz-content-sha256 = hex sha256 of the body).
- Keeps 14 days: LIST (ListObjectsV2) and DELETE objects older than 14 days.
- logEvent 'info' "backup: uploaded N MB" or 'warn' "backup failed: <reason>". Never print secrets.
- Also provide `node scripts/backup-r2.mjs restore <date>`, which downloads and decrypts to /tmp/xcoder-restore-<date>.tar.gz (no automatic overwrite).

## deploy/once/030-backup-timer.sh (runs as root once)
- systemd service + timer `xcoder-backup` running `/usr/bin/node /home/ubuntu/xcoder/scripts/backup-r2.mjs` as user ubuntu daily at 21:30 UTC (03:00 IST), Persistent=true. Then daemon-reload and enable --now the timer.
