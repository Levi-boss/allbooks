# Publishing a verified APK

The release key stays unchanged. `shared` signs release builds with v2 (Android
7.0–8.1) and v3 (Android 9+); debug still uses the standard debug key. Enabling
v3 does not rotate the key or create a proof-of-rotation lineage.

1. Wait for **Build APK** on the intended commit to pass. Download
   **AllBooks-release** and extract `app-release.apk`. The APK's versionCode is
   deterministic: `major * 10000 + minor * 100 + patch` from `appVersionName`
   (0.4.8 -> 408), so a local build of the same version carries the same code.
2. Rename that APK to `BookMriya-<version>.apk`, attach it to the GitHub release
   draft, write your notes, and publish. Attach exactly one APK before publishing.
3. **Release APK verification** downloads that *attached* APK, requires verified
   v2 + v3 and the existing release certificate, then appends `## Verify the APK`
   to the release notes. The table contains the actual asset filename, SHA-256,
   signing-certificate SHA-256, and `sha256sum` / `apksigner` verification commands,
   matching v0.4.3. Existing notes (including headings after the section) stay.

The build also puts the verification table in its Actions summary, and uploads
**AllBooks-release-verification** (table + verbose apksigner output). Its filename
is `app-release.apk`; the release workflow uses the asset's renamed filename.
The byte checksum is unchanged by renaming. No signing secrets are needed by the
release workflow, only its repository-scoped `contents: write` token.

## Recovery and limitations

- If the APK is absent, incomplete, ambiguous, signed with another key, or lacks
  either scheme, the release workflow fails without editing the body. Check the
  failed run; never advertise an unverified asset.
- If you upload or replace an asset *after* publishing, run **Release APK
  verification → Run workflow** on the default branch, entering the published
  release tag. GitHub has no release-asset-upload event. Reruns replace the existing
  verification section, not duplicate it. Release-note edits do not trigger a loop.
- This automation starts with releases whose tags contain the merged workflow.
  Older v2-only releases intentionally fail the new policy; do not run it on them.
- Release notes and assets must remain editable. If GitHub immutable releases are
  enabled, this post-publish mechanism cannot edit the body: prepare verification
  text before publishing instead. No repository setting is changed here.

For a read-only rehearsal on a future v2+v3 release:

```sh
python3 .github/scripts/release_verification.py \
  --repo Levi-boss/allbooks --release-tag vX.Y.Z \
  --apksigner "$ANDROID_HOME/build-tools/35.0.0/apksigner" --dry-run
```

Run automation regression tests without Android or signing secrets:

```sh
python3 -m unittest discover -s .github/scripts -v
```
