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

## Lingkup M2 (fitur browser penuh)
- Multi-tab: buat, tutup, pilih tab; satu WebView per tab dipertahankan; judul tab, progress, dan back Android mengikuti tab aktif.
- Toolbar: omnibox + indikator jumlah tab + menu overflow; bottom bar Kembali, Maju, Muat ulang/Berhenti, Tab baru.
- Panel Tab, Unduhan, Riwayat, Bookmark.
- Unduhan via `DownloadManager`: nama file dari `Content-Disposition`/URL, nama unik, cookie + User-Agent WebView diteruskan, file di direktori eksternal khusus aplikasi, daftar unduhan bisa dibuka/dihapus.
- Riwayat (maks 200 entri, dedupe URL) dan bookmark persisten di `SharedPreferences`; tab (URL, judul, tab aktif) juga dipulihkan saat aplikasi dibuka lagi.
- Menu overflow gaya panel ikon+label berdivider: Tab baru, Unduhan, Riwayat, Bookmark, Tambah/Hapus bookmark halaman aktif.
- Beranda internal `pov://home`: kolom cari/URL, tombol cari, grid "Sering dikunjungi" (riwayat urut jumlah kunjungan).
- Tema Material 3 dengan palet Oceanic (dark) dan Lighter (light) dari material-theme.com; chrome UI bergaya Ardia (pill bar bawah dengan tab counter, address pill + load wash, tombol plus).

## Non-goals M2
- Mode privat, pengaturan, sync, ekstensi, tab restore WebView state penuh (hanya URL/judul).
- Fork/build Chromium sendiri, CEF, desktop/iOS.
- Izin runtime (kamera, mikrofon, lokasi, notifikasi), file chooser, upload, autofill.
- Publikasi rilis GitHub dari mesin lokal (dilakukan via GitHub Actions; build lokal sandbox memakai keystore sementara).

## Asumsi
- `applicationId` / namespace: `com.pov.browser`; label "Pov Browser".
- `minSdk = 26`, `targetSdk = 37`, ABI `arm64-v8a`.
- Beranda default: halaman internal `pov://home` (pencarian + "Sering dikunjungi" dari riwayat); mesin pencari default Google (`https://www.google.com/search?q=`), konstanta di `core/src/omnibox.rs`.
- Engine Chromium = Android System WebView di perangkat (versi mengikuti perangkat).
- Unduhan disimpan di direktori eksternal khusus aplikasi (`Android/data/com.pov.browser/files/Download`), tanpa izin penyimpanan.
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
- `app/`: manifest, resource minimal, `MainActivity.kt`, `Theme.kt` (Material 3 + palet material-theme.com), `BrowserScreen.kt` (Compose, pill bar gaya Ardia, panel overlay, host WebView), `BrowserController.kt` (state tab, WebView per tab, DownloadManager, riwayat/bookmark), `BrowserStore.kt` (persistensi `SharedPreferences` + migrasi home lama), `Panels.kt` (panel Tab/Unduhan/Riwayat/Bookmark), `core/PovCore.kt` (wrapper JNI).
- Root Gradle: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, wrapper Gradle 9.5.0.
- `tools/sbx.sh`: `setup | test | build | pull` -> semua eksekusi di sandbox `vps/abib`, repo disalin ke `/home/agent/pov`.
- Docs: root `AGENTS.md` (entry), detail di `.agents/` (`plan.md`, `architecture.md`, `adr/`). Belum ada `README.md`.

## Verifikasi
Dijalankan di sandbox setelah edit terakhir:
- `bash tools/sbx.sh test` -> `cargo fmt --check`, `cargo clippy --all-targets -- -D warnings`, `cargo test` (7 unit test omnibox lulus).
- `bash tools/sbx.sh build` -> `cargo build --release --target aarch64-linux-android`, `./gradlew :app:assembleRelease` -> `BUILD SUCCESSFUL`; APK di `/home/agent/pov/dist/pov-browser-release.apk`, cek `lib/arm64-v8a/libpov_core.so` di APK oleh `tools/remote.sh`.
- Tidak terverifikasi: runtime di perangkat Android nyata (tidak ada perangkat/emulator di sandbox) untuk multi-tab, unduhan, riwayat, bookmark, dan persistensi.
