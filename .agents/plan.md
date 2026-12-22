# Rencana fondasi Pov Browser

## Tujuan
Browser Android milik sendiri: UI Jetpack Compose (Kotlin), engine Chromium dari Android System WebView, logika inti di Rust (`pov-core`) lewat JNI. Referensi arsitektur: jalur Android Ardia (Compose + WebView + Rust mobile core).

## Pengguna
- Pemilik perangkat Android yang mau browser dasar.
- Agen/kontributor yang mengerjakan repo ini.

## Lingkup M1 (fungsi dasar browser)
- Omnibox: input URL atau kata kunci -> URL atau halaman pencarian. Normalisasi di Rust.
- WebView Chromium menampilkan halaman.
- Toolbar: Kembali, Maju, Muat ulang/Berhenti, kolom alamat, progress bar.
- State navigasi sinkron: URL, bisa back/forward, loading.
- Tombol back Android -> riwayat WebView, lalu keluar aplikasi.
- Halaman error sederhana untuk kegagalan muat main frame.
- Default aman: JS + DOM storage aktif; akses file/content mati; mixed content diblokir; Safe Browsing aktif; izin hanya `INTERNET`.

## Non-goals M1
- Multi-tab, bookmark, riwayat, download, mode privat, pengaturan, sync, ekstensi.
- Fork/build Chromium sendiri, CEF, desktop/iOS.
- Izin runtime (kamera, mikrofon, lokasi, notifikasi).
- Release build/keystore.

## Asumsi
- `applicationId` / namespace: `com.pov.browser`; label "Pov Browser".
- `minSdk = 26`, `targetSdk = 37`, ABI `arm64-v8a`.
- Homepage dan mesin pencari default: DuckDuckGo (`https://duckduckgo.com/`), konstanta di `core/src/omnibox.rs`.
- Engine Chromium = Android System WebView di perangkat (versi mengikuti perangkat).
- Semua build/uji di sandbox `vps/abib` lewat `tools/sbx.sh`; lokal hanya edit file.

## Stack
| Component | Version | Evidence |
|---|---|---|
| Kotlin (built-in AGP) + Compose plugin | 2.3.21 | `phinime` sandbox (`build.gradle.kts`), sama-sama AGP 9.3.0 |
| Android Gradle Plugin | 9.3.0 | `~/phinime/build.gradle.kts` di sandbox |
| Gradle | 9.5.0 | `~/phinime/gradle/wrapper/gradle-wrapper.properties`, cache `~/.gradle/wrapper/dists/gradle-9.5.0-bin` |
| Compose BOM | 2026.08.00 | `~/phinime/app/build.gradle.kts` |
| activity-compose | 1.13.0 | idem |
| JDK | 21.0.13.1 | `~/jdk21/bin/java -version` di sandbox |
| Android SDK | platform `android-37.0`, build-tools 37.0.0 | `~/Android/sdk` di sandbox |
| Android NDK | r25c | `~/workspace/ndk/android-ndk-r25c` di sandbox |
| Rust | 1.100.1 (rustup stable) | `rustc --version` di sandbox setelah `tools/sbx.sh setup` |
| crate `jni` | 0.21 | `core/Cargo.lock` |

## Rencana implementasi
- `core/`: crate `pov-core` (`cdylib` + `rlib`): `omnibox.rs` (pure, unit test), `jni_bridge.rs` (fungsi JNI `resolveAddress`).
- `app/`: manifest, resource minimal, `MainActivity.kt`, `BrowserScreen.kt` (Compose + WebView), `core/PovCore.kt` (wrapper JNI).
- Root Gradle: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, wrapper Gradle 9.5.0.
- `tools/sbx.sh`: `setup | test | build | pull` -> semua eksekusi di sandbox `vps/abib`, repo disalin ke `/home/agent/pov`.
- Docs: root `AGENTS.md` (entry), detail di `.agents/` (`plan.md`, `architecture.md`, `adr/`). Belum ada `README.md`.

## Verifikasi
Dijalankan di sandbox setelah edit terakhir:
- `bash tools/sbx.sh test` -> `cargo fmt --check`, `cargo clippy --all-targets -- -D warnings`, `cargo test` (7 unit test omnibox).
- `bash tools/sbx.sh build` -> `cargo build --release --target aarch64-linux-android`, `./gradlew :app:assembleDebug`; APK di `/home/agent/pov/dist/pov-browser-debug.apk` (11.9 MB).
- Cek isi APK: `lib/arm64-v8a/libpov_core.so` (ELF64 AArch64, simbol `Java_com_pov_browser_core_PovCore_resolveAddress` ada), `aapt2 dump badging` -> package `com.pov.browser`, minSdk 26, targetSdk 37, izin `INTERNET`, `apksigner verify` -> Verified (v2).
- Tidak terverifikasi: runtime di perangkat Android nyata (tidak ada perangkat/emulator di sandbox).
