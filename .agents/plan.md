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
- Default aman: JS + DOM storage aktif; akses file/content mati; mixed content diblokir; Safe Browsing aktif; kamera, mikrofon, dan lokasi hanya setelah diizinkan per situs.

## Lingkup M2 (fitur browser penuh)
- Multi-tab: buat, tutup, pilih tab; satu WebView per tab dipertahankan; judul tab, progress, dan back Android mengikuti tab aktif.
- Toolbar: omnibox + indikator jumlah tab + menu overflow; bottom bar Kembali, Maju, Muat ulang/Berhenti, Tab baru.
- Panel Tab, Unduhan, Riwayat, Bookmark.
- Unduhan tersegmentasi dengan mesin sendiri (jeda, lanjut, antrean, latar belakang), hasil di folder `Download` publik; detail di `architecture.md` bagian Unduhan.
- Riwayat (maks 200 entri, dedupe URL) dan bookmark persisten di `SharedPreferences`; tab (URL, judul, tab aktif) juga dipulihkan saat aplikasi dibuka lagi.
- Menu overflow gaya panel ikon+label berdivider: Tab baru, Unduhan, Riwayat, Bookmark, Tambah/Hapus bookmark halaman aktif.
- Beranda internal `pov://home`: carousel maskot profil dan kartu "Riwayat terbaru".
- Tema Material 3 dengan warna dinamis Android (ikut wallpaper dan mode terang/gelap); chrome UI bergaya Ardia (pill bar bawah dengan tab counter, address pill + load wash, tombol plus).

## Fitur terjemahan dan mode desktop
- Terjemahan halaman in-page: deteksi bahasa lokal dari atribut `lang` + heuristik, prompt hanya di halaman bacaan (artikel) yang bahasanya bukan target dan bukan salah satu bahasa di HP. Menekan "Terjemahkan" (dari prompt atau menu) langsung menerjemahkan ke target aktif tanpa memilih bahasa dulu; target default mengikuti locale perangkat dengan fallback Indonesia. Setelah selesai muncul bar notifikasi di atas halaman berisi "Diterjemahkan ke <bahasa>", tombol "Lihat asli", dan tombol gear untuk membuka pemilih bahasa dengan pencarian; mengganti bahasa dari gear langsung menerjemahkan ulang.
- Translator DOM: JS bridge `PovTranslate` mengirim text node per batch ke `BrowserController`, Kotlin memanggil endpoint publik Google `clients5.google.com/translate_a/t?client=dict-chrome-ex` (tanpa API key), lalu JS mengganti teks dan menyimpan teks asli untuk toggle "Tampilkan asli".
- Batas terjemahan: teks awal halaman saja (maks 2000 text node / 80.000 karakter), tanpa `MutationObserver`. Hanya batch yang berada di viewport (+ margin 300px) yang dikirim lebih dulu; scroll/resize memicu scan ulang dan mengirim batch berikutnya. Navigasi atau perubahan URL SPA mereset terjemahan dan memicu deteksi ulang. Endpoint tidak resmi bisa berubah atau kena limit; teks halaman dikirim ke Google hanya setelah user menekan tombol terjemahkan.
- Aturan terjemahan minimal: prompt per halaman, menutup prompt berlaku untuk situs itu sampai aplikasi ditutup, tidak ada aturan persisten "selalu/jangan terjemahkan"; menu manual selalu tersedia.
- Mode desktop per situs, default mati, tersimpan per profil sampai dimatikan atau data situs dihapus; toggle di menu langsung memuat ulang halaman. Di beranda toggle nonaktif karena tidak ada situs.
- Mode desktop best-effort: user-agent Chrome desktop dengan versi Chromium dari WebView + `useWideViewPort` + `loadWithOverviewMode` + injeksi JS (meta viewport `width=1280`, `html { min-width: 1280px }`, override `navigator.platform`, `maxTouchPoints`, `userAgentData`, dan resize event). Client hints/header sisi server tidak bisa diubah dari WebView, sehingga sebagian situs masih bisa mendeteksi perangkat mobile atau tampil rusak.

## Ekstensi
- Pengguna memasang ekstensi dari repositori GitHub publik mana pun (`owner/repo`), diambil dari rilis terbaru, setelah menyetujui izinnya. Format dan API milik Pov sendiri; panduan pembuatnya di `extensions.md`, alasannya di `adr/0002-native-extensions.md`.
- Terpasang per profil. Tidak berjalan di incognito dan di jendela situs terpasang.
- Belum ada: kode Kotlin/DEX yang mengubah UI secara bebas, katalog, repositori privat, ekstensi Chrome, kerja saat Pov ditutup. `apiVersion` di manifest menyisakan ruang untuk menambahkannya.

## Non-goals M2
- Mode privat, pengaturan, sync, tab restore WebView state penuh (hanya URL/judul).
- Fork/build Chromium sendiri, CEF, desktop/iOS.
- Notifikasi situs, panggilan di background, upload folder, penyimpan kata sandi sendiri (Pov memakai pengelola kata sandi pilihan pengguna di Android).
- Publikasi rilis GitHub lewat GitHub Actions; build lokal memakai keystore sementara.
- Terjemahan konten dinamis/SPA berkelanjutan, aturan "selalu/jangan terjemahkan" per situs atau bahasa, spoof client hints/header untuk mode desktop.

## Asumsi
- `applicationId` / namespace: `com.pov.browser`; label "Pov Browser".
- `minSdk = 26`, `targetSdk = 37`, ABI `arm64-v8a`.
- Beranda default: halaman internal `pov://home` (maskot profil + "Riwayat terbaru"); mesin pencari default Google (`https://www.google.com/search?q=`), konstanta di `core/src/omnibox.rs`.
- Engine Chromium = Android System WebView di perangkat (versi mengikuti perangkat).
- Unduhan selesai disimpan di folder `Download` publik; izin penyimpanan hanya di API 26-28.
- Semua build/uji memakai toolchain standar (lihat `README.md`).

## Stack
| Component | Version | Evidence |
|---|---|---|
| Kotlin (built-in AGP) + Compose plugin | 2.3.21 | `build.gradle.kts` |
| Android Gradle Plugin | 9.3.0 | `build.gradle.kts` |
| Gradle | 9.5.0 | `gradle/wrapper/gradle-wrapper.properties` |
| Compose BOM | 2026.08.00 | `app/build.gradle.kts` |
| activity-compose | 1.13.0 | `app/build.gradle.kts` |
| JDK | 17+ | `app/build.gradle.kts` |
| Android SDK | `compileSdk 37` | `app/build.gradle.kts` |
| Android NDK | linker `aarch64-linux-android26-clang` (r25c lokal, 27.0.12077973 di CI) | `README.md`, `.github/workflows/release.yml` |
| Rust | stable, target `aarch64-linux-android` | `.github/workflows/release.yml` |
| crate `jni` | 0.21 | `core/Cargo.toml` |

## Rencana implementasi
- `core/`: crate `pov-core` (`cdylib` + `rlib`): `omnibox.rs` (pure, unit test), `jni_bridge.rs` (fungsi JNI `resolveAddress`).
- `app/`: manifest, resource minimal, `MainActivity.kt`, `Theme.kt` (Material 3 + warna dinamis Android), `BrowserScreen.kt` (Compose, pill bar gaya Ardia, panel overlay, host WebView), `BrowserController.kt` (state tab, WebView per tab, DownloadManager, riwayat/bookmark, terjemahan halaman, mode desktop), `BrowserStore.kt` (persistensi `SharedPreferences` + migrasi home lama), `Panels.kt` (panel Tab/Unduhan/Riwayat/Bookmark), `Translation.kt` (daftar bahasa, deteksi lokal, klien Google Translate, skrip JS translator), `TranslationUi.kt` (banner prompt, bar notifikasi atas dengan aksi asli/gear, pemilih bahasa dengan pencarian), `core/PovCore.kt` (wrapper JNI).
- Root Gradle: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, wrapper Gradle 9.5.0.
- Docs: root `README.md` (gambaran publik: fitur, benchmark, cara build), `AGENTS.md` (entry agen), detail di `.agents/` (`plan.md`, `architecture.md`, `adr/`).

## Verifikasi
Dijalankan setelah edit terakhir:
- `cargo fmt --check`, `cargo clippy --all-targets -- -D warnings`, `cargo test` (7 unit test omnibox lulus).
- `cargo build --release --target aarch64-linux-android` + `./gradlew :app:assembleRelease` -> `BUILD SUCCESSFUL`; APK berisi `classes.dex`, `classes2.dex`, `lib/arm64-v8a/libpov_core.so`.
- Sinkronisasi JS translator dicek dengan parser JS; endpoint `clients5.google.com` diuji (`Hello world` -> `Halo dunia`).
- Tidak terverifikasi: runtime di perangkat Android nyata (tidak ada perangkat/emulator) untuk multi-tab, unduhan, riwayat, bookmark, persistensi, terjemahan, dan mode desktop.
