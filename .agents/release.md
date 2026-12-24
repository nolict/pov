# Release

Workflow: `.github/workflows/release.yml` (`workflow_dispatch`). Hanya jalan dari branch `main`; run dari branch lain di-skip.

## Cara rilis
1. GitHub -> Actions -> **Release** -> Run workflow.
2. Pilih `bump` (`patch`, `minor`, `major`) dan `prerelease` bila perlu.
3. Workflow menghitung versi: jika belum ada tag `v*` -> `0.1.0`; jika ada -> bump dari tag terakhir. `versionCode` = jumlah commit.
4. Build core Rust (`aarch64-linux-android`) + `assembleRelease` (APK ditandatangani keystore release) + changelog dari commit Conventional Commits.
5. Release GitHub dibuat di repo ini sendiri berisi `app-release.apk`, lalu source repo di-tag `vX.Y.Z`. Release memakai `GITHUB_TOKEN` bawaan workflow (`permissions: contents: write`).

## Secret yang wajib diset
- `RELEASE_KEYSTORE` - isi file keystore di-encode base64 (`base64 -w0 release.keystore`).
- `RELEASE_STORE_PASSWORD`
- `RELEASE_KEY_ALIAS`
- `RELEASE_KEY_PASSWORD`

## Keystore (sekali)
```bash
keytool -genkeypair -v -keystore release.keystore -alias pov -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.keystore
```
Jangan commit `release.keystore`.

## Catatan
- Rilis pertama adalah `0.1.0` (belum ada tag).
- Workflow ini belum pernah dijalankan di GitHub; build release pernah diverifikasi lokal dengan keystore sementara, hasil di `dist/pov-browser-release.apk`.
