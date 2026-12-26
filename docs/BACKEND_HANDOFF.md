# Android handoff for the website/backend agent

Public values only. This file never contains a keystore, a password or a private key, and none must ever be added.
Contract implemented by the app: `TUNIVO_API_CONTRACT.md` v1.0.0 (the contract itself is owned by the website repository;
this file records what the Android client **requires** of it and what it **verifies**, so a mismatch is caught on the
backend before a release is published).

Status: integration-ready on the Android side; **not** production-ready until the owner inputs in section 8 exist and the
checks in section 9 pass on a real phone against the real backend. No production APK has been built or distributed.

## 1. Package identity

| Item | Value |
|---|---|
| Production application id (`TUNIVO_ANDROID_PACKAGE_ID`) | `com.tunivo.app` |
| Debug build application id (never published) | `com.tunivo.app.debug` |
| Version in this repository | `versionName 0.2.0`, `versionCode 2` |
| Update channels | `stable` (release builds always), `beta`, `internal` (debug builds only) |

The "0.0.10" figure from the website brief does not match this app. The first APK the backend publishes must have a
`versionCode` strictly higher than any installed build; confirm the real values with the owner.

## 2. Production signing identity (`TUNIVO_SIGNING_CERT_SHA256`)

One permanent production certificate signs every production APK, forever (`docs/RELEASE.md`). The backend stores only its
public SHA-256 fingerprint, never the keystore.

**Not available yet.** No production key exists in this repository or in the agent environment; none was generated or
replaced. The owner supplies the fingerprint, from `keytool -list -v -keystore <file> -alias <alias>` or
`apksigner verify --print-certs <apk>` (lower-case hex, no colons, 64 digits), and sets the identical value in:

1. the backend (`TUNIVO_SIGNING_CERT_SHA256`), used to validate every uploaded APK;
2. the Android release build (`TUNIVO_OFFICIAL_CERT_SHA256`), which pins it in the app. A signed release build is refused if
   this value is missing, is the test certificate, or does not match the certificate of the key that signs.

### Test certificate (NOT production)

`releases/TUNIVO-release.apk` and `download/` hold a throwaway APK signed by `CN=TUNIVO Test`, only to prove the pipeline.
Its public fingerprint is for backend dry-runs against that APK only:

```
SHA-256 57b5edda2cf3026f9fca2ef6941d01c27eeec429d4acf06c960e0808db0e2870
```

Never configure it in production. An APK signed with it can not update an app signed by the production key, and the
Android build rejects it as a pin.

## 3. Endpoints and exact requirements

All under `https://tunivo.aynam.in`. All JSON is UTF-8. Times are ISO-8601 UTC (`2026-01-01T00:00:00Z`).

### 3.1 `GET /api/v1/android/update-check`

Request: exactly four query parameters, no others: `currentVersionCode` (integer), `currentVersionName` (string), `channel`
(`stable|beta|internal`), `installationId` (UUID). Headers: `Accept: application/json`,
`User-Agent: TUNIVO-Android/<versionName> (<versionCode>)`, and `If-None-Match: <etag>` when it has one.

Response `200`, `Content-Type: application/json`, with an `ETag`. Every field below must be present (null where stated):

| Field | Type | Rule enforced by the app |
|---|---|---|
| `success` | boolean | must be `true` |
| `contractVersion` | string | must start with `1.` |
| `policyId` | UUID or null | required (non-null) when `mandatory` is true |
| `policyRevision` | integer >= 0 | must increase whenever the mandatory policy changes; the app never accepts a lower one over a stored mandatory policy |
| `channel` | string | `stable`, `beta` or `internal` |
| `checkedAt` | ISO time | optional use; must parse if present |
| `latestVersion` | string 1-64 | must equal the APK's `versionName` |
| `latestVersionCode` | integer >= 1 or null | must equal the APK's `versionCode`; null means "no release" |
| `minimumSupportedVersionCode` | integer >= 0 | must be `<= latestVersionCode`, else the whole response is rejected and enforces nothing |
| `updateAvailable` | boolean | server's decision for the sent `currentVersionCode` |
| `mandatory` | boolean | true => `updateAvailable` true, `requiredVersionCode == latestVersionCode`, `mandatoryReason` non-null, `policyId` non-null |
| `requiredVersionCode` | integer or null | null when `mandatory` is false |
| `mandatoryReason` | `release_mandatory` / `minimum_supported_version` / null | null when `mandatory` is false |
| `releaseId` | UUID | identifies the release; used in `apkUrl` |
| `releaseTitle` | string or null | shown; bounded to 120 characters |
| `releaseNotes` | array of strings | shown; at most 100 entries of 500 characters |
| `apkUrl` | string | exactly `https://<tunivo.aynam.in or downloads.tunivo.aynam.in>/api/v1/android/releases/{releaseId}/download`; no query, fragment or credentials |
| `sha256` | string | **lower-case** 64-digit hex of the whole APK |
| `fileSize` | integer 1..1 GiB | exact byte length of the APK |
| `publishedAt` | ISO time or null | optional |

"No release": still `200` with `success: true`, `latestVersionCode`, `latestVersion`, `releaseId`, `apkUrl`, `sha256`,
`fileSize`, `policyId`, `requiredVersionCode`, `mandatoryReason` all `null`, `updateAvailable` and `mandatory` `false`,
`releaseNotes` `[]`. (The foundation Worker's `503 release_not_configured` and flat manifest do not match; the app treats
them as a failed check, which never changes a stored lock.)

Other statuses: `304` (with a matching `If-None-Match`), `4xx` (including `429`) and `5xx` are failures; they never clear a
lock and never create one. Send an error body as `{"success":false,"error":{"code":"...","message":"..."}}`.

### 3.2 `PUT /api/v1/android/installations/{installationId}`

Body (all keys present): `installationId` (UUID, equal to the path id), `versionCode` (integer), `versionName` (string),
`channel`, `notificationPermission` (`granted|denied`), `fcmToken` (string or `null`). Response `200`:
`{"success":true,"installationId":"<same id>","registered":true,"serverTime":"...","nextHeartbeatAfterSeconds":<int >= 3600>}`.
The app calls it on first launch, whenever version, channel, permission or token changes, and otherwise no more often than
`nextHeartbeatAfterSeconds`. It is idempotent upsert; the token must never be logged or echoed.

### 3.3 `POST /api/v1/android/events`

Body: `{"installationId":"<UUID>","events":[ ...1 to 50... ]}`. Each event has all of: `eventId` (UUIDv4, stable across
retries, the deduplication key), `eventType`, `clientOccurredAt`, `installedVersionCode` (integer), `targetReleaseId`
(UUID or null), `targetVersionCode` (integer or null), `downloadedBytes` (integer or null), `totalBytes` (integer or null),
`failureCode` (string or null).

- `eventType`: `update_check`, `prompt_impression`, `update_button_clicked`, `apk_download_started`, `apk_download_completed`,
  `installer_launched`, `installer_cancelled`, `install_failed`, `checksum_failed`, `signature_failed`, `package_mismatch`,
  `update_confirmed`, `download_failed`.
- `failureCode`: `network_error`, `http_error`, `download_interrupted`, `checksum_mismatch`, `signature_mismatch`,
  `package_mismatch`, `installer_permission_required`, `installer_cancelled`, `install_failed`, `insufficient_storage`, `unknown`.
- Response `200`: `{"success":true,"acceptedCount":n,"duplicateCount":n,"rejectedCount":n,"serverTime":"..."}`. The app
  discards a batch only after a 2xx; any other answer keeps and retries it. Treat a repeated `eventId` as a duplicate, not an error.

### 3.4 `GET /api/v1/android/releases/{releaseId}/download`

- Answer `302` or `307` with `Location` set to a short-lived signed storage URL on `https` (any host; the app sends no
  credentials there and refuses a redirect carrying user-info or a non-https scheme). The first hop must stay on a trusted
  TUNIVO host. A direct `200` stream is also accepted.
- The storage object must support `Range` requests (`206`) so interrupted downloads resume; serve with
  `Content-Type: application/vnd.android.package-archive` and an identity `Content-Encoding`. The body must be byte-identical to the
  APK that `sha256` and `fileSize` describe.
- **Published only.** Serve this route only for a release that is validated and published. Answer `404` for unknown ids and
  for releases that were never published. Do not delete or unpublish the APK of a release that was ever served as mandatory:
  clients that stored that mandatory policy stay locked until a release with `versionCode >= requiredVersionCode` is installed.
  Withdraw it by publishing a newer release instead; the app then installs the newer release that satisfies the stored lock.

### 3.5 FCM (optional nudge, never authority)

Payload: a `notification` (title, body) plus string `data`: `schemaVersion` = `"1"`, `notificationId`, `type`
(`new_version`, `mandatory_update`, `security_update`, `bug_fix`, `feature_announcement`), `targetReleaseId`,
`route` = `tunivo://updates`; Android `channel_id` = `release_updates`, `click_action` = `TUNIVO_OPEN_UPDATE`.
The app ignores any APK URL, checksum or mandatory flag in a push; it always re-reads `update-check`.

## 4. Publish-time validation the backend must perform (the admin dashboard)

The app trusts the update-check answer for what is published, so the backend is the gate for "validated and published":

1. Parse the uploaded APK server-side (`apksigner verify --print-certs`, `aapt2 dump badging`) before it can become publishable.
2. Package id equals `com.tunivo.app`.
3. APK `versionCode` is strictly higher than every previously published release, and equals `latestVersionCode`.
4. APK `versionName` equals `latestVersion`.
5. APK is signed (v2 or later scheme) and its signing certificate SHA-256 equals `TUNIVO_SIGNING_CERT_SHA256`. Reject any other certificate, including the test certificate.
6. Compute `sha256` (lower-case hex) and `fileSize` from the stored object; never accept them from the uploader.
7. Reject a policy whose `minimumSupportedVersionCode` is above the latest published `versionCode`, and one that would make `requiredVersionCode` differ from `latestVersionCode`.
8. Increase `policyRevision` on every change to the mandatory policy; never lower the effective required version once clients may have stored it.
9. Only after 1-8 pass, mark the release published and start returning it from `update-check` and the download route.

## 5. What the app verifies before installing

Done by `ApkIntegrityVerifier` after download, in this order, and the file is deleted and never reaches the installer if
any step fails: the file length equals `fileSize`; SHA-256 equals `sha256`; the file parses as a signed archive; package id
equals `com.tunivo.app`; `versionCode` equals `latestVersionCode`; `versionName` equals `latestVersion`; its signing
certificate set equals the installed app's set **and**, when `TUNIVO_OFFICIAL_CERT_SHA256` is built in (always, in a
production build), is contained in it. Android's installer then enforces the signature itself.

After install the app re-reads its own `versionCode` and signing identity from the package manager before ending a
mandatory lock. Mandatory rules (no expiry, no grace period, errors never unlock, lower policy revisions never weaken the
lock) are unchanged; see `docs/TUNIVO_ANDROID_UPDATE_SYSTEM.md`.

## 6. Trusted hosts and cleartext

Compiled into release builds: `tunivo.aynam.in`, `downloads.tunivo.aynam.in`. Cleartext is never permitted in release.
Serving APKs from another host needs an app release before the backend switches.

## 7. Release signing separation

Debug builds use Android's debug key and `com.tunivo.app.debug`; release builds use only the owner's production keystore,
supplied by `TUNIVO_STORE_FILE`, `TUNIVO_STORE_PASSWORD`, `TUNIVO_KEY_ALIAS`, `TUNIVO_KEY_PASSWORD` (or an untracked
`keystore.properties`). `.gitignore` blocks keystores, `keystore.properties`, `.env*`, `google-services.json`, and
`ReleaseSecurityTest` fails if one is tracked. See `docs/RELEASE.md`.

## 8. Owner inputs still missing

| Input | Used by |
|---|---|
| Production keystore (created once, stored offline and backed up) | Android release build |
| Its certificate SHA-256 | `TUNIVO_OFFICIAL_CERT_SHA256` (Android) and `TUNIVO_SIGNING_CERT_SHA256` (backend) |
| Real first `versionCode` / `versionName` to publish | `app/build.gradle.kts`, admin dashboard |
| Firebase project, `app/google-services.json` (Android) and service account (backend only) | Optional push |
| Backend implementing sections 3 and 4, including `404` for unpublished downloads | Website repository |

## 9. Verification still required before calling it production-ready

On a real phone, with the real backend and an APK signed by the production key: optional update, mandatory update (lock,
download, verify, install, unlock only after the new version is read), offline with a stored mandatory policy, wrong-key and
tampered APK rejection, cancelled installer, and FCM delivery. None of this has been run: the build environment has no
phone or emulator, no production key and no backend.
