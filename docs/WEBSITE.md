# Website readiness (https://tunivo.aynam.in)

The website is not built here. This repository only prepares the facts a website needs, so that the site, the app and the stores say the same thing.

Branding to use verbatim: **TUNIVO**, "Developed with love under AYNAM", "Made with love by @AmpHitter".

## Machine-readable release data

`website/releases/releases.json` is the single file the site should read. Today it contains no releases and no download link on purpose: the build in this repository is a test build, and a placeholder URL must not be published as a real download.

| Field | Meaning |
|---|---|
| `app` | Name, package id (`com.tunivo.app`), tagline, credit, website |
| `links.privacyPolicy` | https://tunivo.aynam.in/privacy |
| `links.googlePlay` | `null` until a Play listing exists |
| `links.contactEmail` | `null` until a real address exists. The app does not invent one |
| `links.social` | Instagram, YouTube, X, GitHub profiles |
| `minAndroid` | Android 8.0 (API 26) |
| `signingCertSha256` | SHA-256 of the production signing certificate, filled in by the script |
| `latest` | `versionName` of the newest entry, or `null` |
| `releases[]` | Newest first: `versionName`, `versionCode`, `releaseDate`, `notes[]`, `permissions[]`, `minAndroidApiLevel`, and `apk` with `fileName`, `downloadUrl`, `sha256`, `sizeBytes`, `signingCertSha256` |

Add a release only from a production-signed APK:

```bash
python3 tools/release_metadata.py add app/build/outputs/apk/release/app-release.apk \
  --expected-cert-sha256 <production certificate SHA-256> \
  --download-url https://tunivo.aynam.in/downloads/TUNIVO-<version>.apk \
  --notes "What changed" --notes "Another change"
```

The script refuses to write an entry if the real signing certificate differs from the one you pass, if the package is not `com.tunivo.app`, if the URL is not HTTPS, or if the version code is already listed. It computes the SHA-256 and size itself and reads the permissions from the APK.

Upload the APK to the URL you passed before publishing the JSON.

## Privacy page

`website/privacy/index.html` is generated from the same text the app shows (`app/src/main/assets/legal/privacy_policy.md`). It is a standalone page with no scripts and no external requests. Host it at https://tunivo.aynam.in/privacy. After editing the policy, regenerate it:

```bash
UPDATE_WEBSITE=1 ./gradlew :app:testDebugUnitTest --tests '*PrivacyPolicyTest*'
```

`PrivacyPolicyTest` fails if the page and the policy source differ, if a permission in the manifest is missing from the policy, or if the policy names a permission the app does not request.

## Direct APK download: guidance for the page

Only offer APKs that were signed with the production key. Show, next to the download button:

- Package id `com.tunivo.app`, version, release date, Android 8.0 or newer.
- The APK's SHA-256, and the signing certificate SHA-256, so people who care can check the file with `sha256sum` and `apksigner verify --print-certs`.
- The permissions list and a link to the privacy policy.
- Serve the page and the file over HTTPS only. Do not put the keystore, passwords or any signing material on the site or in its JavaScript.

Explain, without trying to avoid Android's own prompts:

- Android may ask the person to allow installs from the browser or file manager they used. That is a normal Android setting for that one app and can be turned off again afterwards.
- Google Play Protect may scan the file and may show a notice for apps it has not seen before. Do not tell people to switch Play Protect off, and do not describe the notice as impossible or as a mistake. A notice is Android doing its job.
- Updates: an APK installed from the website updates only from another APK signed with the same key. Installing a Google Play build over it (or the reverse) will not work, because Play uses a different signing key.

Never publish a differently signed APK under the same package name.
