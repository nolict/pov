# Release

Workflow: `.github/workflows/release.yml` (`workflow_dispatch`). Hanya jalan dari branch `main`; run dari branch lain di-skip.

## Cara rilis
1. GitHub -> Actions -> **Release** -> Run workflow.
2. Pilih `bump` (`patch`, `minor`, `major`) dan `prerelease` bila perlu.
3. Workflow menghitung versi: jika belum ada tag `v*` -> `0.1.0`; jika ada -> bump dari tag terakhir. `versionCode` = jumlah commit.
4. Build core Rust (`aarch64-linux-android`) + `assembleRelease` (APK ditandatangani keystore release) + changelog dari commit Conventional Commits.
5. Release GitHub dibuat di repo ini sendiri berisi `app-release.apk`, lalu source repo di-tag `vX.Y.Z`. Release memakai `GITHUB_TOKEN` bawaan workflow (`permissions: contents: write`).

## Nightly
Untuk mencoba fitur yang belum masuk `main`, misalnya ekstensi.

1. Tag commit di branch kerja: `vX.Y.Z-nightly.YYYYMMDD`, dengan `X.Y.Z` versi stabil yang dituju. Build kedua di hari yang sama: `vX.Y.Z-nightly.YYYYMMDD.2`.
   ```bash
   git tag v0.2.0-nightly.20261227 && git push origin v0.2.0-nightly.20261227
   ```
2. Yang di-push hanya tag; branch kerja tetap lokal. Tag itu menjalankan workflow yang sama, dari isi commit yang di-tag.
3. Hasilnya pre-release di GitHub dengan paket `com.pov.browser.nightly` ("Pov Nightly", logo merah dari `app/src/nightly/res`, `-Pnightly`), jadi bisa dipasang berdampingan dengan versi stabil. `versionCode` dari tanggal dan jam UTC (`yyMMddHH`).

Tag nightly diabaikan saat versi stabil berikutnya dihitung.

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
