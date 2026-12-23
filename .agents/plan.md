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

## Fitur terjemahan dan mode desktop
- Terjemahan halaman in-page: deteksi bahasa lokal dari atribut `lang` + heuristik, prompt di atas bottom bar bila bahasa halaman beda dari target. Menekan "Terjemahkan" (dari prompt atau menu) langsung menerjemahkan ke target aktif tanpa memilih bahasa dulu; target default mengikuti locale perangkat dengan fallback Indonesia. Setelah selesai muncul bar notifikasi di atas halaman berisi "Diterjemahkan ke <bahasa>", tombol "Lihat asli", dan tombol gear untuk membuka pemilih bahasa dengan pencarian; mengganti bahasa dari gear langsung menerjemahkan ulang.
- Translator DOM: JS bridge `PovTranslate` mengirim text node per batch ke `BrowserController`, Kotlin memanggil endpoint publik Google `clients5.google.com/translate_a/t?client=dict-chrome-ex` (tanpa API key), lalu JS mengganti teks dan menyimpan teks asli untuk toggle "Tampilkan asli".
- Batas terjemahan: teks awal halaman saja (maks 2000 text node / 80.000 karakter), tanpa `MutationObserver`. Hanya batch yang berada di viewport (+ margin 300px) yang dikirim lebih dulu; scroll/resize memicu scan ulang dan mengirim batch berikutnya. Navigasi atau perubahan URL SPA mereset terjemahan dan memicu deteksi ulang. Endpoint tidak resmi bisa berubah atau kena limit; teks halaman dikirim ke Google hanya setelah user menekan tombol terjemahkan.
- Aturan terjemahan minimal: prompt per halaman, dismiss hanya untuk halaman aktif, tidak ada aturan persisten "selalu/jangan terjemahkan"; menu manual selalu tersedia.
- Mode desktop per-tab, default mati, tersimpan di `StoredTab` dan ikut dipulihkan saat restore tab; toggle manual di menu overflow langsung reload halaman `http(s)`, sedangkan di `pov://home` flag berlaku untuk navigasi berikutnya.
- Mode desktop best-effort: user-agent Chrome desktop dengan versi Chromium dari WebView + `useWideViewPort` + `loadWithOverviewMode` + injeksi JS (meta viewport `width=1280`, `html { min-width: 1280px }`, override `navigator.platform`, `maxTouchPoints`, `userAgentData`, dan resize event). Client hints/header sisi server tidak bisa diubah dari WebView, sehingga sebagian situs masih bisa mendeteksi perangkat mobile atau tampil rusak.

## Non-goals M2
- Mode privat, pengaturan, sync, ekstensi, tab restore WebView state penuh (hanya URL/judul).
- Fork/build Chromium sendiri, CEF, desktop/iOS.
- Izin runtime (kamera, mikrofon, lokasi, notifikasi), file chooser, upload, autofill.
- Publikasi rilis GitHub dari mesin lokal (dilakukan via GitHub Actions; build lokal sandbox memakai keystore sementara).
- Terjemahan konten dinamis/SPA berkelanjutan, aturan "selalu/jangan terjemahkan" per situs atau bahasa, spoof client hints/header untuk mode desktop.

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
- `app/`: manifest, resource minimal, `MainActivity.kt`, `Theme.kt` (Material 3 + palet material-theme.com), `BrowserScreen.kt` (Compose, pill bar gaya Ardia, panel overlay, host WebView), `BrowserController.kt` (state tab, WebView per tab, DownloadManager, riwayat/bookmark, terjemahan halaman, mode desktop), `BrowserStore.kt` (persistensi `SharedPreferences` + migrasi home lama), `Panels.kt` (panel Tab/Unduhan/Riwayat/Bookmark), `Translation.kt` (daftar bahasa, deteksi lokal, klien Google Translate, skrip JS translator), `TranslationUi.kt` (banner prompt, bar notifikasi atas dengan aksi asli/gear, pemilih bahasa dengan pencarian), `core/PovCore.kt` (wrapper JNI).
- Root Gradle: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, wrapper Gradle 9.5.0.
- `tools/sbx.sh`: `setup | test | build | pull` -> semua eksekusi di sandbox `vps/abib`, repo disalin ke `/home/agent/pov`.
- Docs: root `AGENTS.md` (entry), detail di `.agents/` (`plan.md`, `architecture.md`, `adr/`). Belum ada `README.md`.

## Verifikasi
Dijalankan di sandbox setelah edit terakhir:
- `bash tools/sbx.sh test` -> `cargo fmt --check`, `cargo clippy --all-targets -- -D warnings`, `cargo test` (7 unit test omnibox lulus).
- `bash tools/sbx.sh build` -> `cargo build --release --target aarch64-linux-android`, `./gradlew :app:assembleRelease` -> `BUILD SUCCESSFUL`; APK di `/home/agent/pov/dist/pov-browser-release.apk` dan `/mnt/sdcard/pov-browser-release.apk`, berisi `classes.dex`, `classes2.dex`, `lib/arm64-v8a/libpov_core.so`.
- Sinkronisasi JS translator dicek dengan parser JS; endpoint `clients5.google.com` diuji (`Hello world` -> `Halo dunia`).
- Tidak terverifikasi: runtime di perangkat Android nyata (tidak ada perangkat/emulator di sandbox) untuk multi-tab, unduhan, riwayat, bookmark, persistensi, terjemahan, dan mode desktop.
