# PAO BARBER Android release signing

## Why this matters
Android only permits an in-place APK update when the package ID and signing certificate match the installed app. Every later release must also use a higher `versionCode`.

The app currently uses package ID `com.paobarber.app.offline.v2`. Keep this value unchanged for updates to this installation line.

## One-time setup
1. Create a private Android upload/release keystore on a trusted computer. Use a strong, unique store password and key password.
2. Keep at least two secure backups of the keystore and record the passwords and alias in a password manager. Losing the keystore means future APKs cannot update this installation line.
3. Never commit the keystore, passwords, or Base64 keystore contents to this repository.
4. In GitHub repository Settings → Secrets and variables → Actions, create these repository secrets:
   - `PAO_RELEASE_KEYSTORE_BASE64`: Base64-encoded bytes of the keystore file.
   - `PAO_RELEASE_STORE_PASSWORD`: keystore password.
   - `PAO_RELEASE_KEY_ALIAS`: key alias.
   - `PAO_RELEASE_KEY_PASSWORD`: key password.
5. Run the `Build PAO BARBER signed Release APK` workflow manually. It stops if any required secret is missing.

## Release procedure
- Keep `applicationId` exactly `com.paobarber.app.offline.v2`.
- Keep using the same keystore and alias for every release.
- Increase `versionCode` for every published update; never reuse or decrease it.
- Test the release APK on a spare device or test installation first.
- Before installing a signed release over the current debug-signed APK, export a backup, uninstall the debug-signed app, install the signed release, then restore the backup. Android will not update an APK signed with a different certificate in place.
- Verify backup restore and daily/history totals before distributing the APK.

## Current limitation
The repository workflow is prepared to consume the four secrets, but this repository change does not create the keystore or configure GitHub Secrets. Those are private account-level actions and must be completed by the repository owner. Do not publish a release APK until the secrets are configured and the signing certificate has been verified.
