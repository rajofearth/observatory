# Reciprocal Windows → Android day summary (lab source)

Devices → choose desktop → choose date → Check and receive selected day.
Only summaries for that selected approved desktop and date are downloaded, up to
eight matching records per explicit action. No polling, background sync, file picker
or unrelated inbox contents opened. The device view shows verified Windows
foreground activity, measured coverage, unknown, idle/locked, sender timezone and
revision, and optional explicitly sent app labels and available battery/memory/storage.
Missing values remain unknown and separate device totals are never summed as unique time.
Other device scopes are unavailable, not guessed. Ordinary file transfers exclude
reserved stats MIME/kind.

## Trust boundaries

Existing pinned owner registry and signed descriptor/session; current local phone
receive+stats, desktop send+stats and nonrevoked verified P-256 signing key. Recheck
registry throughout network operations, before durable storage and before ACK.
Manifest kind stats, encrypted MIME application/vnd.observatory.stats-v1+json,
exact name obs-stats-YYYY-MM-DD.json. Verify signed manifest, identity and scope,
expected ciphertext lengths/hash, AES-GCM decrypt, exact plaintext length/hash,
canonical UTF-8 JSON, inner OBS1-STATS signature and exact typed schema.
192KiB payload and eight chunk cap; no unexpected fields, paths, URLs, precise location
or Windows movement projection. Real Windows intervals allowed only when valid,
nonoverlapping and consistent with observed aggregates; browsing domain always null.
No fabricated Android/Windows combined timeline.

Keystore-protected Store encryption at rest, per-owner/device/date cache file.
A verified stable source ID and timezone for that device/day must not silently change;
stale versions never replace newer; same revision with differing document is rejected;
identical or stale verified transfer may acknowledge only after the retained valid
cache record is checked. Explicit owner registry revocation hides data and blocks
new acceptance. Previously unsigned cache is never implicitly trusted/migrated.
Maximum 128 cached rows and 24MiB encrypted summary disk use. Receipt records are
separate and capped at 1024, retained for retry. No silent purge or automatic deletion;
full cache refuses new writes. A future user-managed retention UI may be needed.
File fsync, atomic rename, parent and cache directory fsync via public Android APIs,
and authenticated readback precede ACK. A replay rechecks the cache before ACK.
Storage or readback failure leaves no successful ACK. ACK failure retains cache and
receipt for retry. User's original data and other device records never replaced.

## Evidence

- Official Android API30 all-source ECJ compile passed.
- 24 synthetic host checks for exact typed Windows summary and receipt order:
  signature/owner/sender mismatch, tamper, private label/routes/extra keys,
  revision replay/conflict/new source, wrong filename, corrupted chunk,
  persistence failure no ACK, duplicate receive revalidates durable store and
  signed ACK, reserved MIME ordinary queue denial.
- Earlier Android→desktop projection 20 checks and baseline RelayMobileTest passed.
- Independent actual C++ sender → Java receiver through synthetic loopback relay
  is separately reported by the native transport owner.
- Added Robolectric API30 actual encrypted local cache/revision/UI selection and
  missing-current-registry visibility checks under tests/native/media. The prior
  documented Maven dependency restore failure (Java DNS/proxy, then very slow
  local official-artifact mirror) persists; these new runtime tests are authored
  but not run. Device-specific rendering, hardware Keystore, real fsync behavior on
  ColorOS and real user pairing await authorized device QA.
- No production, phone, original release, user data or keys touched.
