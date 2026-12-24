<p align="center">
  <img src=".agents/logo/pov-icon.svg" width="112" alt="Pov Browser">
</p>

<h1 align="center">Pov Browser</h1>

<p align="center">Browser Android dengan UI Jetpack Compose, engine Chromium dari Android System WebView, dan logika inti Rust <code>pov-core</code> lewat JNI.</p>

Pov Browser ditujukan untuk pemilik perangkat Android (arm64-v8a) yang mau browser ringan dengan adblock, unduhan tersegmentasi, profil terpisah, dan default privasi ketat. Targetnya hanya Android; tidak ada build desktop atau iOS.

## Benchmark

![Benchmark Pov Browser](.agents/benchmark.png)

## Fitur

- Multi-tab dengan deck tab ala kartu, grid drag-and-drop untuk mengatur urutan, pin tab, dan tutup semua dengan undo.
- Adblock memakai crate Brave `adblock` (daftar filter dan scriptlet uBlock Origin), blokir popup, dan tombol lewati hitung mundur.
- Unduhan tersegmentasi dengan antrean, jeda/lanjut, dan pekerjaan latar belakang; hasil masuk folder `Download` publik.
- Profil: 8 profil dengan data terpisah, maskot obsidian, pintasan layar utama, dan mode incognito dengan tab stack sendiri.
- Terjemahan halaman in-page: deteksi bahasa lokal, lalu teks dikirim ke endpoint publik Google Translate hanya setelah tombol terjemahkan ditekan.
- Mode desktop per situs, mode baca (Readability), dan saran address bar dari riwayat serta Google.
- Riwayat, bookmark, dan bottom sheet untuk link atau gambar yang ditahan (salin, bagikan, buka di tab baru).
- Izin per situs untuk kamera, mikrofon, lokasi, dan DRM; upload file didukung.
- Tema Material 3 dengan warna dinamis Android, status bar mengikuti warna halaman, dan splash screen animasi.

Default keamanan WebView: akses file/content mati, mixed content diblokir, Safe Browsing aktif, dan hanya http/https yang dibuka.

## Prasyarat

Semua build dan pengujian berjalan di sandbox `vps/abib` lewat `tools/sbx.sh`. Mesin lokal hanya untuk edit file.

`bash tools/sbx.sh setup` memasang toolchain di sandbox: JDK 21, Android SDK 37, NDK r25c, dan Rust stable dengan target `aarch64-linux-android`.

## Mulai

```bash
bash tools/sbx.sh setup   # sekali saja
bash tools/sbx.sh test    # cargo fmt + clippy + test
bash tools/sbx.sh build   # APK release -> dist/ dan /mnt/sdcard/pov-browser-release.apk
bash tools/sbx.sh pull    # ambil APK ke dist/
```

Aplikasi memakai `minSdk 26`, `targetSdk 37`, ABI `arm64-v8a`, dan package `com.pov.browser`.

## Struktur proyek

- `app/` - modul Android: `MainActivity.kt`, `BrowserScreen.kt`, `BrowserController.kt`, `BrowserStore.kt`, `Panels.kt`, `HomePage.kt`, `Profiles.kt`, `Reader.kt`, `Translation.kt`, `core/PovCore.kt`
- `core/` - crate Rust `pov-core`: `omnibox.rs` (normalisasi alamat dan pencarian), `adblock.rs`, `jni_bridge.rs`
- `tools/sbx.sh` - satu-satunya jalan sync/build/test ke sandbox
- `.agents/` - dokumentasi proyek dan aset (logo, maskot profil, benchmark)
- `.github/workflows/release.yml` - rilis lewat GitHub Actions (bump versi, build APK, GitHub Release)

## Dokumentasi

- [AGENTS.md](AGENTS.md) - pintu masuk aturan agen dan perintah
- [.agents/plan.md](.agents/plan.md) - lingkup, asumsi, dan non-goals
- [.agents/architecture.md](.agents/architecture.md) - batas modul, alur data, dan detail fitur
- [.agents/adr/0001-android-webview-rust-core.md](.agents/adr/0001-android-webview-rust-core.md) - keputusan WebView + Rust core
- [.agents/release.md](.agents/release.md) - cara rilis
