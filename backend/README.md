# Optional private backend

Deploy this directory as a dedicated Vercel Node API project. Configure a **private** Vercel Blob store, which supplies BLOB_READ_WRITE_TOKEN through the platform integration. Do not use a public blob store or share access to the provider dashboard.

Generate two independent random 32+ character URL-safe tokens in a trusted local environment. Retain the plaintext securely and set only their SHA-256 hex digests in the deployment configuration: OBS_WRITE_SHA256 and OBS_READ_SHA256. Never put the actual tokens or hashes in source, example files, chat, scripts, or public logs.

- GET /api/health: public status only.
- POST /api/sync: write-only bearer and validated aggregate envelope.
- GET /api/read: read-only bearer and validated kind/date.

Build the APK with OBSERVATORY_SYNC_ORIGIN set to your own HTTPS origin. Pair explicitly using its write token. Set the bridge's OBSERVATORY_SYNC_ORIGIN and OBSERVATORY_READ_TOKEN in the trusted host environment, not the MCP tool arguments. No origin means no real network access by the bridge; a local app build needs no backend.

Run node --test backend/lib/common.test.js from the repository root for the offline contract tests. Verify your private deployment's denied anonymous access and read/write scope separation using fictional data before using real device summaries. Keep deployment credentials and private device summaries under the owner's control.

This repository contains backend source, not the maintainer's deployed private service, its configuration, its credentials, or reports.
