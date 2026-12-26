# AGENTS.md

Baca file ini dulu sebelum menyentuh repo.

## Aturan branch (WAJIB, baca dulu sebelum ngoding)
- `main` WAJIB selalu stabil. Detail lengkap: `.agents/branching.md`.
- Semua perubahan kode dikerjakan di branch kerja lokal terpisah; jangan pernah ngoding/commit langsung di `main`.
- Branch kerja hanya lokal: JANGAN di-push ke GitHub. GitHub hanya berisi `main`.
- Fitur yang belum stabil atau belum terverifikasi JANGAN di-merge ke `main`.
- Setelah commit di branch kerja atau setelah merge ke `main`, WAJIB kembali ke branch kerja lama (`git checkout <branch-kerja>`); jangan biarkan repo tertinggal di `main`.

Aturan khusus mesin ini (kalau ada) ada di `AGENTS.local.md` yang tidak di-commit. Ikuti juga file itu.

## Project overview
- **Purpose:** Pov Browser - browser Android (arm64-v8a) dengan UI Jetpack Compose, engine Chromium dari Android System WebView, dan logika inti Rust `pov-core` lewat JNI.
- **Stack:** Kotlin 2.3.21 + AGP 9.3.0 + Gradle 9.5.0 + Compose BOM 2026.08.00; Rust stable (crate `jni` 0.21).
- **Target:** Android only, `minSdk 26`, `targetSdk 37`, package `com.pov.browser`.

Repository map:
| Path | Purpose |
|---|---|
| `app/` | Modul Android (`BrowserScreen.kt`, `BrowserController.kt`, `BrowserStore.kt`, `Panels.kt`, `MainActivity.kt`, `extensions/`, `core/PovCore.kt`) |
| `core/` | Crate Rust `pov-core`: `omnibox.rs`, `adblock.rs`, `jni_bridge.rs` |
| `site/` | Landing page statis (Vite, React hanya saat build), untuk Vercel dengan Root Directory `site` |
| `.github/workflows/release.yml` | Release manual (bump version -> tag, build APK, GitHub Release) |
| `README.md` | Gambaran publik: fitur, benchmark, cara build |
| `.agents/` | Dokumentasi proyek: `plan.md`, `architecture.md`, `branching.md`, `adr/`, `extensions.md`, `release.md`, `skills/`; aset di `logo/`, `profiles/`, `benchmark.png` |

## Commands
Semua perintah dijalankan dari root repo dengan toolchain standar (lihat `README.md`).

| Task | Command |
|------|---------|
| test Rust (fmt + clippy + test) | `cd core && cargo fmt -- --check && cargo clippy --all-targets -- -D warnings && cargo test` |
| bangun `libpov_core.so` | `cargo build --release --target aarch64-linux-android --manifest-path core/Cargo.toml`, lalu salin ke `app/src/main/jniLibs/arm64-v8a/` |
| build APK release | `./gradlew :app:assembleRelease` |
| website (dev / build + lint) | `cd site && npm install`, lalu `npm run dev` / `npm run build && npm run lint` |
| release | GitHub Actions -> Release (lihat `.agents/release.md`) |

## Commit message
Wajib bahasa Inggris, satu baris, Conventional Commits.

```
<type>: <short imperative summary>
```

- Types: `feat`, `fix`, `style`, `chore`, `refactor`, `docs`, `test`, `perf`.
- Tanpa scope, tanpa titik di akhir, maksimal 72 karakter, tanpa body.
- Tanpa baris atribusi (`Co-Authored-By`, `Generated with ...`).

## Git workflow
- Kerjakan perubahan di branch kerja lokal terpisah. Setelah perubahan selesai dan terverifikasi, commit ke branch kerja tanpa perlu diminta ulang; jangan commit langsung ke `main`.
- Push ke GitHub hanya untuk `main`. Branch kerja lokal jangan pernah di-push.
- Merge ke `main` hanya jika fitur sudah stabil dan terverifikasi. Fitur yang belum stabil tetap di branch kerja.
- Sebelum push/merge ke `main`, selalu `git fetch origin` dan gabungkan commit terbaru `origin/main` (rebase atau merge). Kalau `main` punya commit kontribusi baru, wajib diamankan: selesaikan konflik dengan mempertahankan perubahan kontributor, jangan menimpa atau force-push.
- Jangan commit file yang tidak terkait perubahan (misalnya artefak lokal).
- Setelah commit atau merge ke `main` selesai, kembalikan checkout ke branch kerja lama (`git checkout <branch-kerja>`); jangan biarkan repo tertinggal di `main`.

## Constraints
### MUST
- Docs proyek di `.agents/` (root `AGENTS.md` hanya entry point).
- Pure Android (tidak ada target desktop/iOS).
- Jaga default keamanan WebView di `PageSettings.kt` dan `PageClient.kt` (file/content access mati, mixed content diblokir, hanya http/https).
- Nama simbol JNI harus cocok: `Java_com_pov_browser_core_PovCore_resolveAddress`.

### NEVER
- Jangan commit `app/src/main/jniLibs/`, `app/build/`, `core/target/`, `dist/`, `local.properties`.
- Jangan tambah dependency tanpa kebutuhan nyata.
- Jangan commit/push tanpa izin eksplisit user.

## Definition of Done
1. `cargo fmt -- --check`, `cargo clippy --all-targets -- -D warnings`, dan `cargo test` lulus di `core/`.
2. `./gradlew :app:assembleRelease` lulus dengan `lib/arm64-v8a/libpov_core.so` ada di APK.
3. Docs di `.agents/` diperbarui kalau perilaku/struktur berubah.
4. Klaim verifikasi hanya dari perintah yang benar-benar dijalankan.

## Rules and skills
- Baca `.agents/plan.md` untuk lingkup dan asumsi.
- Baca `.agents/architecture.md` sebelum mengubah batas modul atau WebView.
- Keputusan engine/Rust core: `.agents/adr/0001-android-webview-rust-core.md`.
- Membuat, mem-port, atau menguji ekstensi: skill `.agents/skills/pov-extension/SKILL.md`.
- Release: `.agents/release.md`.
