# Releasing TUNIVO

TUNIVO's production APKs are published by the owner through the website admin dashboard (self-managed release management) and downloaded by the app from the official backend. An Android App Bundle (`.aab`) for Google Play is optional and is a separate distribution channel. Everything is signed with keys that only the owner holds. This repository never contains them.

## One permanent production signing identity

Every production APK of `com.tunivo.app` that the website publishes must be signed with the **same** certificate, for the life of the app. Android refuses to update an installed app with an APK signed by a different certificate, and TUNIVO's own verification refuses it first (it also fails closed on key rotation, which is unsupported). Consequences:

- Generate **one** production keystore, once. Treat it as irreplaceable: if it is lost or leaked, existing installs can never receive an update and every user must uninstall and reinstall.
- Its SHA-256 certificate fingerprint is the single source of truth. It is configured in three places, which must be identical: the Android release build (`TUNIVO_OFFICIAL_CERT_SHA256`), the backend (`TUNIVO_SIGNING_CERT_SHA256`), and your own offline record.
- The throwaway test certificate (`CN=TUNIVO Test`, SHA-256 `57b5edda...0e2870`) is never the production identity. The release build refuses it.
- Debug builds use Android's debug key and application id `com.tunivo.app.debug`. They never share a signing configuration with production.
- The Play upload key described below is a different thing. Google Play re-signs with Google's own app signing key, so a Play-installed app and a website-APK install can not update each other. If both channels are ever offered, tell users, and never publish a second certificate under the same package name through the website.

## Keys for the optional Google Play channel: upload key and app signing key

| | Upload key | App signing key |
|---|---|---|
| Who holds it | You (the developer) | Google, under Play App Signing |
| What it signs | The `.aab` you upload to Play Console | The APKs that Google Play delivers to phones |
| If it is lost | Ask Play support to reset it (possible because Google holds the app signing key) | Cannot be replaced after the app is published, which is why Google holds it |
| Used in this repo | Yes, through `keystore.properties` or environment variables | Never. It does not exist on your machine |

For the website APK, the key in `keystore.properties` is the permanent production identity above, not a resettable upload key. Do not reuse a Play upload key for it unless you are content that it also becomes that permanent identity.

## One-time setup: create the production keystore

Run this on your own machine, store the result outside the repository, and never share the file or its passwords. This is the permanent production identity; choose a long validity (the example is about 27 years):

```bash
keytool -genkeypair -v \
  -keystore ~/secure/tunivo-production.keystore \
  -alias tunivo-production \
  -keyalg RSA -keysize 4096 -validity 10000
```

This repository does not generate production keys for you and nothing in the build creates one.

### Back up and recover the keystore

- Keep at least two encrypted copies of the keystore file in two different places (for example a password manager's secure file storage plus an encrypted offline drive).
- Store the keystore password, key alias and key password in a password manager, separate from the keystore file.
- Record the certificate fingerprint so you can confirm a restored file is the right one: `keytool -list -v -keystore ~/secure/tunivo-production.keystore -alias tunivo-production` and note the SHA-256 line.
- Test a restore once: copy the backup to a clean location and run the `keytool -list` command against it.
- For the website APK there is no reset: a lost key ends in-place updates. For the optional Play channel only, a lost upload key can be reset in Play Console (Setup, App signing).

## Supplying the credentials to a build

Credentials are read, in this order, from environment variables or from an untracked `keystore.properties` in the project root.

| Setting | Environment variable | `keystore.properties` key |
|---|---|---|
| Keystore path | `TUNIVO_STORE_FILE` | `storeFile` |
| Keystore password | `TUNIVO_STORE_PASSWORD` | `storePassword` |
| Key alias | `TUNIVO_KEY_ALIAS` | `keyAlias` |
| Key password | `TUNIVO_KEY_PASSWORD` | `keyPassword` |
| Official certificate SHA-256 (public, 64 hex digits) | `TUNIVO_OFFICIAL_CERT_SHA256` | pass `-Ptunivo.officialCertSha256=...` or set it in the environment |

`keystore.properties.example` shows the format with placeholders only. Copy it to `keystore.properties` (ignored by Git) and fill in your values. `.gitignore` also blocks `*.jks`, `*.keystore`, `*.p12`, `*.pem`, `*.key`, `*.aab` and `*.idsig`.

Debug builds use Android's debug key and a different application id (`com.tunivo.app.debug`), so they can never replace a production install.

## Building

```bash
export TUNIVO_STORE_FILE=~/secure/tunivo-production.keystore
export TUNIVO_STORE_PASSWORD=...        # from your password manager
export TUNIVO_KEY_ALIAS=tunivo-production
export TUNIVO_KEY_PASSWORD=...
export TUNIVO_OFFICIAL_CERT_SHA256=...  # 64 hex digits, public

./gradlew :app:testDebugUnitTest :app:lintDebug      # checks
./gradlew :app:bundleRelease                         # Play Store bundle
./gradlew :app:assembleRelease                       # signed APK for direct download
```

Outputs:

- Bundle for Play Console: `app/build/outputs/bundle/release/app-release.aab`
- Signed APK: `app/build/outputs/apk/release/app-release.apk`

A signed release build also checks the pin: it fails if `TUNIVO_OFFICIAL_CERT_SHA256` is missing, is the test certificate, or differs from the certificate of the key that is about to sign. That check exists because an app pinned to the wrong fingerprint would reject its own updates and could never leave a mandatory-update lock. Obtain the value with `keytool -list -v -keystore <file> -alias <alias>` (remove the colons, lower-case it) and confirm it is the same one given to the backend.

Without credentials, `assembleRelease` and `bundleRelease` stop with a message that lists exactly which values are missing; they do not fall back to the debug key and they do not quietly produce an unsigned file. Pass `-Ptunivo.allowUnsignedRelease=true` only for a size or lint check; the result is not installable and must never be distributed.

Raise `versionCode` (and `versionName`) in `app/build.gradle.kts` for every upload. Play rejects a repeated `versionCode`.

## Verify before publishing

```bash
BT=$ANDROID_HOME/build-tools/<version>
$BT/apksigner verify --print-certs -v app/build/outputs/apk/release/app-release.apk
jarsigner -verify -certs app/build/outputs/bundle/release/app-release.aab
$BT/aapt2 dump badging app/build/outputs/apk/release/app-release.apk | head -1   # package, versionCode, versionName
sha256sum app/build/outputs/apk/release/app-release.apk app/build/outputs/bundle/release/app-release.aab
python3 tools/release_metadata.py inspect app/build/outputs/apk/release/app-release.apk
```

Check that the certificate SHA-256 equals your recorded production key fingerprint, that the package is `com.tunivo.app`, and that the version is the one you intend. `git ls-files | grep -Ei 'keystore|\.jks|\.p12|\.pem|keystore\.properties'` must print nothing. `ReleaseSecurityTest` runs these repository checks in `./gradlew :app:testDebugUnitTest`.

## Files in this repository that are test builds

`releases/` and `download/` contain APKs signed with a throwaway test key that was created only to try the app on emulators and phones. They are not production builds, their signing key is not the production key, and they must not be offered on the website or in any store. An app signed with the test key cannot be updated by a production-signed build.
