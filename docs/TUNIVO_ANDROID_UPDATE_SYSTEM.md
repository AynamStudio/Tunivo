# TUNIVO Android update system

Integration requirements, behaviour and test procedures of the Android update module. The module implements
`TUNIVO_API_CONTRACT.md` **v1.0.0** (maintained by the website/backend side; it is not copied into this repository,
so a change to it must be reflected here and in `UpdateManifest.kt`). Where this document and the contract differ, the
contract wins and this document is wrong.

Rules followed while building this: no endpoint name, JSON field name or mandatory-update rule is invented by the
Android side; response parsing is typed and strict; unknown response properties are ignored; the production package id
and signing identity are untouched; no private key, keystore or password is stored or shared. The status of what has and
has not been verified is in section 16.

## 1. What it does

- Asks the backend whether a newer release exists (launch, return to foreground, Settings, every 12 hours in the
  background, and when an update notification is tapped).
- **Optional update**: a dismissible dialog (version, notes, size, Update Now and Later). Later hides it for 24 hours for
  that version; Settings > Updates > Check for updates always shows it again. Nothing is ever installed silently.
- **Mandatory update**: the backend says `mandatory: true` for this installed version. The whole app locks: playback
  stops, notifications and rooms are shut down, and a full-screen "Update Required" page offers only Update Now plus
  support/privacy information. The lock is stored on the phone, so it survives restart, process death and being offline.
- Downloads the APK into app-private storage, verifies size, SHA-256, package id, version code and signing certificate, and
  only then opens Android's installer. Installation needs the person's confirmation.
- Registers a random installation id (and, if permitted, the push token) and reports update events.

## 2. Endpoints used (contract section 4)

Base URL is fixed to `https://tunivo.aynam.in` in release builds. A debug build may use `-Ptunivo.updateBaseUrl=...`.

| Purpose | Request | Notes |
|---|---|---|
| Update check (4.1) | `GET /api/v1/android/update-check?currentVersionCode=&currentVersionName=&channel=&installationId=` | Exactly these four query parameters. `Accept: application/json`, `User-Agent: TUNIVO-Android/<name> (<code>)`. Sends `If-None-Match` with the stored ETag; a `304` re-applies the stored body. |
| Registration (4.2) | `PUT /api/v1/android/installations/{installationId}` | Body `installationId, versionCode, versionName, channel, notificationPermission, fcmToken`. Path id equals body id. |
| Events (4.3) | `POST /api/v1/android/events` | Body `installationId, events[1..50]`. |
| APK (4.4) | `GET {apkUrl}` = `/api/v1/android/releases/{releaseId}/download` | Answers with a 302/307 to a short-lived signed storage URL. |

`channel` is `stable`, `beta` or `internal`. Release builds always send `stable`. A debug build sends `stable` unless
built with `-Ptunivo.updateChannel=beta|internal`.

### 2.1 Update-check response handling

`UpdateManifest.parse` accepts a 200 only if all of this holds, otherwise the whole response is treated as a failed check
(it can never lock the app or start a download):

- `success` is `true` and `contractVersion` starts with `1.`; `channel` is a known value.
- `policyRevision` is an integer; `updateAvailable` and `mandatory` are real booleans.
- If `latestVersionCode` is null the answer is "no release": `updateAvailable`, `mandatory`, `requiredVersionCode`,
  `mandatoryReason` must be false/null, and the app treats it as up to date.
- Otherwise: `latestVersion` (1-64 chars), integer `minimumSupportedVersionCode` that is not above `latestVersionCode`,
  `releaseId` and (when present) `policyId` are UUIDs, `releaseTitle` is bounded to 120 characters and each of at most 100
  release notes to 500, with control characters removed.
- `mandatory: true` requires `updateAvailable`, `requiredVersionCode == latestVersionCode`, a `mandatoryReason`
  (`release_mandatory` or `minimum_supported_version`) and a `policyId`. `mandatory: false` requires
  `requiredVersionCode` and `mandatoryReason` to be null.
- `apkUrl` is `https` (cleartext only in a debug build), on a trusted host (`tunivo.aynam.in`, `downloads.tunivo.aynam.in`,
  or the debug override), has no credentials, and its path is exactly `/api/v1/android/releases/{releaseId}/download`.
- `sha256` is 64 **lower-case** hexadecimal digits; `fileSize` is a positive integer of at most 1 GiB.

The app does not recompute the server's rule. It only compares integer version codes: mandatory applies when
`mandatory && requiredVersionCode != null && installedVersionCode < requiredVersionCode`; optional when
`updateAvailable && installedVersionCode < latestVersionCode`. Version names are never compared.

## 3. Mandatory update enforcement (contract section 3)

`UpdatePolicyGate` owns the lock. It is persisted synchronously (`SharedPreferences.commit`) in `tunivo_update`, excluded
from backup, and holds the contract's required fields (`policyId`, `policyRevision`, `requiredVersionCode`,
`minimumSupportedVersionCode`, `latestVersionCode`, `apkUrl`, `sha256`, `fileSize`) plus `receivedAt`.

Rules, each covered by tests:

1. A lock never expires into an unlock. There is no grace timer and no "Later" for a mandatory update.
2. HTTP errors, timeouts, 5xx, 429, unconfigured (`release_not_configured`) answers, malformed bodies, optional responses
   and "no release" responses never clear the lock.
3. The lock ends only when the installed package has `versionCode >= requiredVersionCode` **and** its signing identity is the
   official one (a non-empty signer set contained in the pinned `TUNIVO_OFFICIAL_CERT_SHA256` set; without a pinned value
   any signer is accepted, see section 8). Download completion, installer launch, the installer's success callback or
   cancelling are not enough: the state is re-read from the package manager when the app is opened.
4. A newer mandatory response is stored. A response with a lower `policyRevision`, or a lower required version, never
   weakens the stored requirement. A non-mandatory response cannot erase the lock while installed < required.
5. Before any mandatory policy has ever been received, a backend outage locks nothing and playback continues.
6. The app never installs a lower version code (a rollback or downgrade only changes what the backend offers; an installed
   version at or above the requirement is simply "up to date").

Enforcement while locked: `MainActivity` stops all normal operation and `UpdateGate` shows only the update screen; the
playback service refuses to start playback; room and hotspot work is stopped; deep links (for example room invites) are
discarded. Allowed while locked: the update download, retry and installer handoff, network settings, privacy information
and the support/contact pages that exist in the app. Process death does not release anything: the lock is read again at
process start (`enforceIfLocked`) before anything else runs.

Known limit: clearing the app's data wipes the stored lock; with no policy stored the app behaves as a fresh install until
its next successful check. Force-stopping gives no callback, and the persisted lock is applied on the next start.

## 4. Offline behaviour

| Situation | Result |
|---|---|
| Never received a mandatory policy, backend or network down | Normal use; the failed check is retried later. |
| Mandatory policy stored, device offline, app restarted | Locked on start; Update Now shows an offline message with Retry. |
| Mandatory policy arrives while playing | Playback stops immediately, once; the update screen appears. |
| Stored mandatory policy, later optional / no-release / error answer | Still locked. |
| Update installed while offline (sideloaded or earlier download) | Unlocks on next open because the installed version and identity satisfy the lock. |

## 5. Persistence

`UpdatePreferences` (`tunivo_update`, no backup): the lock, the last known release, the last 200 body with its ETag keyed by
`versionCode|versionName|channel`, the random installation id (UUIDv4), heartbeat time, last-registered fingerprint, the
event queue (kept until the backend accepts a batch; at most 100 stored), dismissal times, the pending-install marker.

## 6. Download and verification

- `UpdateDownloader` streams into `filesDir/updates`, off the main thread, with progress, a free-space check (plus a 50 MB
  margin) and Range-based resume. Every attempt starts again at `apkUrl` so a fresh signed redirect is obtained.
- The first hop must be the trusted TUNIVO download route. The route answers with a redirect to the short-lived signed
  storage URL; later hops may go to any `https` host (no embedded credentials, at most four redirects) because that host is
  not known in advance. The bytes are accepted only after the checks below, whatever host served them.
- `ApkIntegrityVerifier`, all must pass before the installer is offered the file:
  1. file size equals `fileSize` and SHA-256 equals `sha256`;
  2. Android's package manager parses the archive and its signature verifies;
  3. package id equals the installed app's; `versionCode` and `versionName` equal the announced release;
  4. the signing certificate equals the installed app's certificate and, when the build supplies it, is in the pinned
     official set.
  On any failure the file is deleted, the installer is not opened, an error is shown with Retry, and a lock stays.

## 7. Installation

`ApkInstaller` uses a `PackageInstaller` session with Android's confirmation screen; the result reaches
`InstallResultReceiver` (not exported). If installs from TUNIVO are not allowed, an "Allow installs" step opens Android's
"Install unknown apps" screen and continues when the person returns. Cancel or failure leaves a mandatory lock in place.
Android restarts the app after a self-update, and `update_confirmed` is sent only on the next launch when the installed
version code reaches the one that was pending. No silent install, root, hidden API or privileged permission is used.

## 8. Package id and signing identity

- Production application id: `com.tunivo.app` (debug builds add `.debug`). Unchanged. Signing configuration unchanged.
- Release builds are signed with credentials from the environment or an untracked `keystore.properties`
  (`docs/RELEASE.md`). Nothing secret is committed.
- Android only installs an update signed with the same key as the installed app. The verifier rejects a differently signed
  APK first.
- One permanent production signing identity signs every production APK (`docs/RELEASE.md`). The app pins its SHA-256 as
  `TUNIVO_OFFICIAL_CERT_SHA256=<64 hex digits>`: a wrong-key APK is rejected, and a lock can only end while the installed
  app carries that identity. **The production fingerprint is not in this repository** (no production key exists in it).
  A signed release build refuses to run when the pin is missing, is the test certificate, or differs from the certificate
  of the key about to sign, so an unpinned or mispinned production build cannot be produced by accident. An unpinned build
  (debug) falls back to "same signer as the installed app". See `docs/BACKEND_HANDOFF.md`.
- Debug and release signing are separate: debug uses Android's debug key and `com.tunivo.app.debug`.
- Key rotation through Android's signing lineage is not supported by the signer-equality rule (it fails closed).

## 9. Push notifications (contract section 7)

Push is a nudge. The app is fully functional with notifications denied or no Firebase configured.

- Payload: `notification` (title, body) plus string `data`: `schemaVersion` = `"1"`, `notificationId`, `type`
  (`new_version`, `mandatory_update`, `security_update`, `bug_fix`, `feature_announcement`), `targetReleaseId`,
  `route` = `tunivo://updates`; Android `channel_id` = `release_updates`, `click_action` = `TUNIVO_OPEN_UPDATE`.
- The app ignores a message whose `schemaVersion` is not `1`, whose `type` is unknown or whose `route` differs. A payload
  never carries an APK URL, checksum or mandatory authority, and any such field is ignored. An update-type message makes the
  app fetch the manifest; `feature_announcement` only shows a notice.
- Tapping a notification (action `TUNIVO_OPEN_UPDATE`, handled by `MainActivity`) triggers a fresh check and shows the update
  UI (or the lock screen). Background messages carrying a `notification` block are shown by the system on the
  `release_updates` channel, which the app creates at start.
- FCM acceptance is not delivery; nothing in the app depends on a push arriving.
- Setup: add the Android app `com.tunivo.app` to a Firebase project, put `google-services.json` at `app/google-services.json`
  (git-ignored; the plugin is applied only when the file exists), and keep the service-account credentials on the backend only.
- The token is sent in the registration only when Firebase produced one, Android's notification permission is granted and the
  person has not turned update notifications off in Settings. It is never logged or echoed.

## 10. Permissions

| Permission | Why |
|---|---|
| `REQUEST_INSTALL_PACKAGES` | Hand a verified update to Android's installer. |
| `INTERNET` (already present) | Update checks and downloads. |
| `POST_NOTIFICATIONS` (already present) | Update notices (optional; requested on first playback and from Settings). |
| Added by libraries: push receive, run at startup | FCM delivery; re-schedule the 12 hour check after reboot. |

Compliance: `REQUEST_INSTALL_PACKAGES` and self-installing updates are not allowed for apps distributed through Google
Play. This system is for the direct-download APK; a Play build must remove it and use Play's update mechanism.

## 11. Registration and events

Registration (`DeviceRegistrar`): sent on first launch, when version, version name, channel, notification permission or
token change, and otherwise no more often than the server's `nextHeartbeatAfterSeconds` (at least 3600; stored as the next
allowed time). `notificationPermission` is `granted` or `denied` from Android's notification state.

Events (`UpdateAnalytics`): exactly the contract's 13 `eventType` values (`update_check`, `prompt_impression`,
`update_button_clicked`, `apk_download_started`, `apk_download_completed`, `installer_launched`, `installer_cancelled`,
`install_failed`, `checksum_failed`, `signature_failed`, `package_mismatch`, `update_confirmed`, `download_failed`). Every
event has all keys (`eventId`, `eventType`, `clientOccurredAt`, `installedVersionCode`, `targetReleaseId`,
`targetVersionCode`, `downloadedBytes`, `totalBytes`, `failureCode`), with nulls where not applicable. The `eventId` is a
random UUIDv4 created once and reused on every retry; batches are at most 50; events leave the queue only after a 2xx.
`failureCode` is only from the contract's list (`network_error`, `http_error`, `download_interrupted`, `checksum_mismatch`,
`signature_mismatch`, `package_mismatch`, `installer_permission_required`, `installer_cancelled`, `install_failed`,
`insufficient_storage`, `unknown`); free text is never sent. Download-completed, installer-launched and update-confirmed are
separate events. Events older than 25 days are dropped locally. Sending never blocks or affects enforcement.

Things the first design recorded but the contract has no event for (dismissal, lock activated, playback stopped for a
mandatory update, unlocked) are **not sent**.

## 12. Settings and build configuration

Settings > Updates shows the current version and build, release channel, last check, Check for updates (manual checks
always run and always offer the update), the available release and notes, and the update-notification switch.

| Setting | Release | Debug |
|---|---|---|
| Base URL | `https://tunivo.aynam.in` (fixed) | production unless `-Ptunivo.updateBaseUrl=...` |
| Trusted hosts | `tunivo.aynam.in`, `downloads.tunivo.aynam.in` | those plus the override's host |
| Cleartext | never | only for `10.0.2.2`, `localhost`, `127.0.0.1` (debug network security config) |
| Channel | `stable` | `stable`, or `-Ptunivo.updateChannel=beta|internal` |
| Official cert pin | `TUNIVO_OFFICIAL_CERT_SHA256` or `-Ptunivo.officialCertSha256` | same |

Authenticity of the policy rests on TLS to a fixed host plus the validation in section 2.1. The response body is not
separately signed; signing it (for example an Ed25519 signature checked against a public key embedded in the app) is
recommended hardening and needs a backend change.

## 13. Testing

Automated (`./gradlew :app:testDebugUnitTest`, JVM and Robolectric):

- `UpdatePolicyTest`, `UpdateManifestTest`, `UpdateConfigTest`: decision rules, strict validation, no-release answer, apkUrl route.
- `UpdateApiContractTest`: the real HTTP client against a local server: the four query parameters, headers, ETag/304, error
  envelope, PUT registration body and heartbeat, token rules, event shape, eventId reuse, 50-event batching, no-release.
- `MandatoryUpdateEnforcementTest`: offline scenarios, restart persistence, persisted fields, time and errors never unlock,
  revision monotonicity, optional/no-release answers cannot erase the lock, identity check at unlock.
- `ApkIntegrityVerifierTest`, `UpdateDownloaderTest` (including redirect to a signed URL, credentials and cleartext
  redirects refused), `UpdateFlowTest` (whole workflow with only the installer and package manager faked),
  `PushMessageTest`, `MandatoryUpdateUiTest`, `PrivacyPolicyTest`.

Local mock backend: `tools/mock_update_server.py` implements the contract shapes (update-check with ETag, installations,
events, download redirect) from a real APK you provide, with scenarios `optional`, `mandatory`, `minimum`, `uptodate`,
`norelease`, `invalid`, `error`, switchable while it runs. It is a development tool only.

## 14. Manual test procedures

Prerequisites: a phone or emulator, `adb`, the Android SDK. Build two debug APKs with the same debug key.

```
./gradlew :app:assembleDebug -Ptunivo.updateBaseUrl=http://127.0.0.1:8765
cp app/build/outputs/apk/debug/app-debug.apk /tmp/tunivo-v2.apk
./gradlew :app:assembleDebug -Ptunivo.updateBaseUrl=http://127.0.0.1:8765 -Ptunivo.versionCode=3 -Ptunivo.versionName=0.3.0
cp app/build/outputs/apk/debug/app-debug.apk /tmp/tunivo-v3.apk
adb install -r /tmp/tunivo-v2.apk
adb reverse tcp:8765 tcp:8765
```

Debug builds append `-debug` to the version name, so the second build is `0.3.0-debug`; pass exactly that to `--latest-name`.
The release version in this repository is `0.2.0` (versionCode 2). A "0.0.10" figure mentioned elsewhere does not match this
app and is not used.

### Optional update

1. `tools/mock_update_server.py --apk /tmp/tunivo-v3.apk --latest-code 3 --latest-name 0.3.0-debug --scenario optional`
2. Open TUNIVO: the dialog appears with current and new version, notes and size. Music and rooms work behind it.
3. Tap Later. Relaunch within 24 hours: no dialog. Settings > Updates > Check for updates shows it again.
4. Tap Update Now: progress, "Verifying the update", Android's install screen. Confirm, reopen: version 0.3.0-debug.
5. Cancel the Android install screen instead: TUNIVO is unaffected.

### Mandatory update while offline

1. Reinstall v2 (`adb install -r -d /tmp/tunivo-v2.apk`). Start the mock with `--scenario mandatory`, start music, then open TUNIVO.
2. Expected: music stops, playback notification disappears, "Update Required" fills the screen, only Update Now plus support
   links. Back does not reveal the app.
3. Stop the mock and turn data and Wi-Fi off. Force-close and reopen (also from recents and any media notification): still
   locked. Update Now shows an offline message with Retry.
4. Reconnect, restart the mock, tap Update Now. Download, verification, installer. Cancel: still locked. Retry and confirm.
5. Reopen: the normal app appears only once it has read version 0.3.0-debug (build 3).
6. Switch the mock to `norelease`, `optional` or `error` while locked (`curl -X POST localhost:8765/_scenario/<name>`): the lock stays.

Also: a tampered file (bytes differ from the advertised checksum), an APK signed by a different key, and notifications disabled.

## 15. Deployment checklist

- [ ] Backend returns the contract shapes over HTTPS (the foundation Worker currently returns 503 `release_not_configured` and a flat manifest; the contract requires a 200 with nulls and the full response).
- [ ] `apkUrl` is `https://<download-host>/api/v1/android/releases/{releaseId}/download`, with the real lower-case SHA-256 and size of the published APK.
- [ ] The published APK is signed with the production key; its `versionCode` equals `latestVersionCode` and its `versionName` equals `latestVersion`.
- [ ] Owner supplies the production signing certificate SHA-256: set `TUNIVO_OFFICIAL_CERT_SHA256` for the release build and the backend's `TUNIVO_SIGNING_CERT_SHA256`.
- [ ] `app/google-services.json` supplied and the backend sends contract-shaped FCM messages (optional).
- [ ] Privacy policy at `https://tunivo.aynam.in/privacy` regenerated from `privacy_policy.md`.
- [ ] Section 14 completed on a real phone with the real backend and a production-signed APK.

## 16. Verification status

Executed here: the unit and Robolectric suites in section 13 and Android lint pass; the mock server was exercised with
`curl` (200, ETag, 304). **Not executed**, and required before this can be called production-ready: an on-device
mandatory-update run against the real backend with a production-signed APK, installs through Android's installer on several
Android versions, FCM delivery with a real Firebase project, and any test of the real backend (none of its endpoints were
available; the app is verified only against the contract and a local mock). The build environment has no usable emulator or
phone, and no production signing key exists in this repository.

## 17. Open points for the backend side

- A locked app installs the newest published release that satisfies the lock (`latestVersionCode >= requiredVersionCode`, `policyRevision >= lock`), so withdrawing the originally locked build does not strand it. The backend must still keep the APK of a mandatory release downloadable until a higher release replaces it.
- Foundation Worker returns 503 and a flat manifest; align with contract 4.1 (acknowledged in the contract).
- Production signing certificate fingerprint and the real versionCode/versionName of the first published APK are owner inputs.
- The contract defines no event for lock activation or dismissal; none are sent.
- Response signing (section 12) is optional hardening and not in the contract.
