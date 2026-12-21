# WGKeyTest pairing relay

Production: **https://wgkeytest-pairing.qmurzik7.workers.dev**. The Worker and D1 database belong to qmurzik's Cloudflare account. No ChatGPT hosting, external scripts, fonts, analytics or third-party relay fallback is used.

The phone needs no account. A random QR session lasts 120 seconds. Owner and sender use separate 256-bit bearer capabilities, stored only as SHA-256 digests. The phone encrypts the WGKeyBot key for the TV with P-256 ECDH, HKDF-SHA256 and AES-256-GCM. The public key travels in the URL fragment and is removed from browser history. The relay never receives plaintext keys or VK login credentials.

D1 batches atomically claim each message once and immediately remove its ciphertext from the database. The TV must confirm before it decrypts and consumes a one-time key. Sender receipts show confirmation, application and the final outcome. Applying/results have a 60-second grace period. Expired records are rejected on access and purged on API calls and by the scheduled GitHub Actions cleanup (every 15 minutes, best effort). Cleanup never affects the logical 120-second expiry. Cloudflare may retain database recovery backups; only ciphertext and capability digests are ever stored.

Registration is limited to 20 attempts per IP per minute; bodies are streamed with a 48,000-byte cap. Responses use no-store, same-origin checks, a restrictive CSP and no-referrer. Application logs contain only a fixed failure event, never request bodies, authorization headers or key values. Workers request tracing is sampled at 1% and invocation logs are disabled.

## Check and build

```sh
node --test relay/worker.test.mjs
node relay/build.mjs
```

Node 24 is used for the SQLite-backed D1 test adapter. `relay/dist/worker.mjs` is a standalone ES module; it embeds `page.html` and `phone.js`. No npm packages or CLI are needed for this build.

## Deploy through Cloudflare REST API

The account's authorized Cloudflare connection is used to upload `relay/dist/worker.mjs` as multipart `application/javascript+module` with `metadata` as `application/json`. `deployment.json` contains non-secret metadata. The D1 binding is `DB`, and `schema.sql` is applied before upload. Enable the Worker's `workers.dev` subdomain, then use the included `.github/workflows/relay-cleanup.yml` for expiry cleanup. Cloudflare’s five free account cron slots were already occupied; no existing schedule was changed and no paid upgrade was made. The Worker also exports a `scheduled` handler if a Cloudflare cron slot becomes available. API tokens must remain private and are not included here.

Endpoints:

- `PUT /api/{id}`: register with owner bearer.
- `POST /api/{id}/message`: submit `{pk, nonce, ciphertext}` with sender receipt bearer.
- `GET /api/{id}/message`: owner claims ciphertext exactly once.
- `POST /api/{id}/confirm`: owner confirms TV import.
- `POST /api/{id}/result`: owner sets fixed status code.
- `GET /api/{id}/result`: sender reads its receipt.
- `DELETE /api/{id}`: owner cancels.
- `GET /health`: service health.
- `POST /maintenance/prune`: remove expired rows only; no capability is needed because this cannot access or change a live session.

Cloudflare Workers/D1 free-tier limits apply; no paid subscription was added for this service. If a custom domain is preferred, bind it to this Worker and update `PAIRING_RELAY_URL` in the Android build.
