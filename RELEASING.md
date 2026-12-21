# Releasing Osiris

A release has two parts that are made on purpose by different hands: the **APK**, signed by CI with the
release key, and the **manifest**, signed by you with the manifest key. A phone trusts the manifest key
(built into the app) to say which APK and which packs are current, so a stolen CI secret cannot push
code to phones.

## One-time set up

1. **Release key (APK).** Make it once, keep two copies somewhere offline, never commit it:

   ```
   keytool -genkeypair -v -keystore osiris-release.jks -alias osiris -keyalg RSA -keysize 4096 -validity 36500
   ```

   Losing this key means no phone can update to a new APK again (Android refuses a different key).
   Never ship a debug-signed APK to users for the same reason.
   (The fingerprint of the original Orion release key belongs to its author; put the SHA-256 of your own key here once you have made it.)
2. **Repository secrets** (Settings, Secrets and variables, Actions):
   `OSIRIS_KEYSTORE_BASE64` (`base64 -w0 osiris-release.jks`), `OSIRIS_KEYSTORE_PASSWORD`,
   `OSIRIS_KEY_ALIAS`, `OSIRIS_KEY_PASSWORD`, and for the build to know where to download from:
   `OSIRIS_MANIFEST_URLS` and `OSIRIS_MANIFEST_KEYS` (secrets, the same values as `osirisManifestUrls` and
   `osirisManifestKeys` in a local `local.properties`), plus `OSIRIS_SGDB_KEY` (the `sgdbKey` SteamGridDB API key).
   Variables: `OSIRIS_MANIFEST_CHANNEL` (default `stable`) and
   `OSIRIS_REPORT_URL` (where crash reports go; leave empty for a build with no such option).
3. **Manifest key.** Made with `python -I tools/manifest/osiris_manifest.py keygen <name> <folder>`; its public half goes in the
   app, the private half stays on your machine (a hardware token is better). Keep a second public key in the
   app's list so the first can be rotated.

## A release

1. Raise `versionCode` and `versionName` in `app/build.gradle`, write what changed, commit.
2. `git tag v<versionName>` and push the tag. CI runs the tests, checks that the tag matches `versionName`,
   builds `assembleRelease`, signs it, and attaches `Osiris-v<versionName>.apk` and its `.sha256` to a
   **draft** release. Read it, then publish it.
3. Publish the packs and the signed manifest from your machine:

   ```
   python -I tools/manifest/publish.py --channel stable --base-url <https://...> --key <manifest key.pem> --key-name <name> --upload
   ```

   (see the top of `publish.py` for the GitHub and R2 options). Start with a small `rollout` and raise it.
4. To stop a bad release, publish a manifest that withdraws it; phones that have not updated keep what they have.

## What CI does not do

It does not hold the manifest key, publish packs, or bundle the system packs into the APK (the APK is slim; the
packs are downloaded at first start). For an APK that carries them for offline testing, build locally with
`-PbundlePacks`.
