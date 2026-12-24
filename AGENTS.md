# AGENTS.md

Baca file ini dulu sebelum menyentuh repo.

## Project overview
- **Purpose:** Pov Browser - browser Android (arm64-v8a) dengan UI Jetpack Compose, engine Chromium dari Android System WebView, dan logika inti Rust `pov-core` lewat JNI.
- **Stack:** Kotlin 2.3.21 + AGP 9.3.0 + Gradle 9.5.0 + Compose BOM 2026.08.00; Rust stable (crate `jni` 0.21).
- **Target:** Android only, `minSdk 26`, `targetSdk 37`, package `com.pov.browser`.

Repository map:
| Path | Purpose |
|---|---|
|`app/`|Modul Android (`BrowserScreen.kt`, `BrowserController.kt`, `BrowserStore.kt`, `Panels.kt`, `MainActivity.kt`, `core/PovCore.kt`)|
| `core/` | Crate Rust `pov-core`: `omnibox.rs`, `jni_bridge.rs` |
| `tools/sbx.sh` | Satu-satunya jalan build/test: salin repo + eksekusi di sandbox `vps/abib` |
|`.github/workflows/release.yml` | Release manual (bump version -> tag, build APK, GitHub Release) |
| `README.md` | Gambaran publik: fitur, benchmark, prasyarat, cara build/test |
| `.agents/` | Semua dokumentasi: `plan.md`, `architecture.md`, `adr/`, `release.md`; aset di `logo/`, `profiles/`, `benchmark.png` |

## Commands
Semua perintah dijalankan dari root repo di mesin lokal, tetapi eksekusi nyata terjadi di sandbox `vps/abib`.

| Task | Command |
|------|---------|
| setup (sekali) | `bash tools/sbx.sh setup` |
| test (cargo test + clippy + fmt) | `bash tools/sbx.sh test` |
|build APK release|`bash tools/sbx.sh build` (otomatis pull ke `dist/` + salin ke `/mnt/sdcard/pov-browser-release.apk`)|
|ambil APK ke `dist/`|`bash tools/sbx.sh pull`|
|release|GitHub Actions -> Release (lihat `.agents/release.md`)|

APK di sandbox: `/home/agent/pov/dist/pov-browser-release.apk`.
Wajib: setiap selesai build, APK release disalin ke `/mnt/sdcard/pov-browser-release.apk`.

## Commit message
Wajib bahasa Inggris, satu baris, Conventional Commits.

```
<type>: <short imperative summary>
```

- Types: `feat`, `fix`, `style`, `chore`, `refactor`, `docs`, `test`, `perf`.
- Tanpa scope, tanpa titik di akhir, maksimal 72 karakter, tanpa body.
- Tanpa baris atribusi (`Co-Authored-By`, `Generated with ...`).

## Git workflow
- Setelah perubahan selesai dan terverifikasi, commit lalu push ke `main` tanpa perlu diminta ulang.
- Sebelum push, selalu `git fetch origin` dan gabungkan commit terbaru `origin/main` (rebase atau merge). Kalau `main` punya commit kontribusi baru, wajib diamankan: selesaikan konflik dengan mempertahankan perubahan kontributor, jangan menimpa atau force-push.
- Jangan commit file yang tidak terkait perubahan (misalnya artefak lokal).
- Setelah semua selesai (commit, push, dan sinkron dengan `origin/main`), kembalikan checkout ke branch awal kerja (`abib`); jangan biarkan repo tertinggal di `main`.


## Constraints
### MUST
- Semua build, test, lint, install toolchain di sandbox `vps/abib` lewat `sbx --cloud` / `tools/sbx.sh`.
- Docs proyek di `.agents/` (root `AGENTS.md` hanya entry point).
- Pure Android (tidak ada target desktop/iOS).
- Jaga default keamanan WebView di `BrowserScreen.kt` (file/content access mati, mixed content diblokir, hanya http/https).
- Nama simbol JNI harus cocok: `Java_com_pov_browser_core_PovCore_resolveAddress`.

### NEVER
- Jangan jalankan `cargo`, `gradle`, `rustc`, atau install toolchain di mesin lokal (Android arm64 chroot).
- Jangan commit `app/src/main/jniLibs/`, `app/build/`, `core/target/`, `dist/`, `local.properties`.
- Jangan tambah dependency tanpa kebutuhan nyata.
- Jangan commit/push tanpa izin eksplisit user.

## Definition of Done
1. `bash tools/sbx.sh test` lulus (test, clippy, fmt).
2. `bash tools/sbx.sh build` lulus, APK release berisi `lib/arm64-v8a/libpov_core.so`.
3. Docs di `.agents/` diperbarui kalau perilaku/struktur berubah.
4. Klaim verifikasi hanya dari perintah yang benar-benar dijalankan.

## Rules and skills
- Baca `.agents/plan.md` untuk lingkup dan asumsi.
- Baca `.agents/architecture.md` sebelum mengubah batas modul atau WebView.
- Keputusan engine/Rust core: `.agents/adr/0001-android-webview-rust-core.md`.
- Release: `.agents/release.md`.
