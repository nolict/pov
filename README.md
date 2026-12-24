<p align="center">
  <img src=".agents/logo/pov-icon.svg" width="112" alt="Pov Browser">
</p>

<h1 align="center">Pov</h1>

<p align="center">
  Browser Android ringan dengan adblock, unduhan tersegmentasi, dan profil terpisah.<br>
  UI Jetpack Compose, engine Chromium dari Android System WebView, logika inti Rust lewat JNI.
</p>

## Benchmark

![Benchmark Pov](.agents/benchmark.png)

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

## Build sendiri

Prasyarat:

- JDK 17+
- Android SDK platform 37 dan build-tools 37.0.0
- Android NDK r25c
- Rust stable dengan target `aarch64-linux-android` (`rustup target add aarch64-linux-android`)

```bash
# uji logika inti Rust
cd core
cargo fmt -- --check
cargo clippy --all-targets -- -D warnings
cargo test
cd ..

# bangun library Rust untuk arm64-v8a
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang"
cargo build --release --target aarch64-linux-android --manifest-path core/Cargo.toml
mkdir -p app/src/main/jniLibs/arm64-v8a
cp core/target/aarch64-linux-android/release/libpov_core.so app/src/main/jniLibs/arm64-v8a/libpov_core.so

# bangun APK release
./gradlew :app:assembleRelease
```

APK release ada di `app/build/outputs/apk/release/`. Untuk menandatangani APK, kirim properti `-PRELEASE_STORE_FILE`, `-PRELEASE_STORE_PASSWORD`, `-PRELEASE_KEY_ALIAS`, dan `-PRELEASE_KEY_PASSWORD` ke `./gradlew`.

Aplikasi memakai `minSdk 26`, `targetSdk 37`, ABI `arm64-v8a`, dan package `com.pov.browser`.
