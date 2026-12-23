# Release

Workflow: `.github/workflows/release.yml` (`workflow_dispatch`).

## Cara rilis
1. GitHub -> Actions -> **Release** -> Run workflow.
2. Pilih `bump` (`patch`, `minor`, `major`) dan `prerelease` bila perlu.
3. Workflow menghitung versi: jika belum ada tag `v*` -> `0.1.0`; jika ada -> bump dari tag terakhir. `versionCode` = jumlah commit.
4. Build core Rust (`aarch64-linux-android`) + `assembleRelease` (APK ditandatangani keystore release) + changelog dari commit Conventional Commits.
5. Release GitHub dibuat di `RELEASES_REPO` berisi `app-release.apk`, lalu source repo di-tag `vX.Y.Z`.

## Secret dan variable yang wajib diset
Secrets:
- `RELEASE_KEYSTORE` - isi file keystore di-encode base64 (`base64 -w0 release.keystore`).
- `RELEASE_STORE_PASSWORD`
- `RELEASE_KEY_ALIAS`
- `RELEASE_KEY_PASSWORD`
- `RELEASES_PAT` - token GitHub (repo) yang boleh membuat release di `RELEASES_REPO`.

Variables:
- `RELEASES_REPO` - `owner/repo` tujuan GitHub Release (boleh repo ini sendiri).

## Keystore (sekali)
```bash
keytool -genkeypair -v -keystore release.keystore -alias pov -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.keystore
```
Jangan commit `release.keystore`.

## Catatan
- Rilis pertama adalah `0.1.0` (belum ada tag).
- Workflow ini belum pernah dijalankan di GitHub; verifikasi build release dilakukan di sandbox `vps/abib` dengan keystore sementara (`/home/agent/pov-release.keystore`, dibuat otomatis oleh `tools/remote.sh build`), hasil di `dist/pov-browser-release.apk`.
