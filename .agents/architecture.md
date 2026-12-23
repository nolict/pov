# Arsitektur Pov Browser

## Ringkasan
Aplikasi Android tunggal (`:app`) dengan engine render Chromium dari Android System WebView. UI Compose mengatur toolbar, panel (Tab/Unduhan/Riwayat/Bookmark), dan host WebView. `BrowserController` memegang state tab, satu WebView per tab, unduhan via `DownloadManager`, serta riwayat/bookmark; `BrowserStore` mempersistenkan data di `SharedPreferences`. Logika inti murni (normalisasi alamat) ada di crate Rust `pov-core`, dipanggil lewat JNI.

```mermaid
flowchart LR
  UI[Compose UI<br/>BrowserScreen + Panels] -->|navigate / goBack / tab| CTL[BrowserController]
  CTL -->|loadUrl| WV[WebView per tab<br/>Chromium]
  CTL -->|simpan/muat| STORE[BrowserStore<br/>SharedPreferences]
  CTL -->|enqueue/query| DM[DownloadManager]
  UI -->|resolveAddress| JNI[PovCore.kt<br/>System.loadLibrary]
  JNI --> CORE[Rust pov-core<br/>omnibox]
  WV -->|callback URL, judul, progress, error, download| CTL
```

## Modul
| Path | Tanggung jawab |
|---|---|
| `app/src/main/java/com/pov/browser/MainActivity.kt` | Activity, edge-to-edge, pasang Compose |
| `app/src/main/java/com/pov/browser/Theme.kt` | Tema Material 3: palet Oceanic (dark) + Lighter (light) dari material-theme.com, typography kustom |
| `app/src/main/java/com/pov/browser/BrowserScreen.kt` | Chrome UI: bottom bar overlay gaya Ardia (address pill mentok kiri + load wash, tombol tab baru, tab counter di kanan, digeser via `graphicsLayer` mengikuti IME tanpa me-resize WebView), tombol tiga titik membuka menu overlay in-window ikon+label+divider (Tab baru/Unduhan/Riwayat/Bookmark) plus baris shortcut ikon tanpa teks di bawah menu (tab sebelumnya, tab berikutnya, refresh/stop, bookmark), auto-select semua teks saat address field fokus, host WebView, overlay beranda, panel overlay, back handler. |
| `app/src/main/java/com/pov/browser/HomePage.kt` | Beranda internal (`pov://home`): kolom pencarian/URL + grid "Sering dikunjungi" dari riwayat (urut jumlah kunjungan) |
| `app/src/main/java/com/pov/browser/BrowserController.kt` | State tab, WebView per tab, navigasi, home page internal (`HOME_PAGE = "pov://home"`), download (`DownloadManager`), riwayat + hitungan kunjungan, bookmark, halaman error |
| `app/src/main/java/com/pov/browser/BrowserStore.kt` | Persistensi tab aktif, riwayat (termasuk jumlah kunjungan), bookmark di `SharedPreferences` (JSON via `org.json`) + migrasi tab home DuckDuckGo lama ke beranda internal |
| `app/src/main/java/com/pov/browser/Panels.kt` | Panel Tab (deck stack ala Ardia: kartu preview tertumpuk horizontal dengan geometri proporsional layar, header favicon/judul/tutup di atas kartu, geser horizontal + snap, geser atas tutup tab, geser bawah pin/unpin tab, menu tutup semua tab, thumbnail WebView, bar bawah pill jumlah tab + kolom cari tab + tombol tab baru), Unduhan, Riwayat, Bookmark |
| `app/src/main/java/com/pov/browser/core/PovCore.kt` | Deklarasi `external fun resolveAddress` + `System.loadLibrary("pov_core")` |
| `core/src/omnibox.rs` | Pure function `resolve_address(input)` + konstanta homepage/search; unit test |
| `core/src/jni_bridge.rs` | Simbol JNI `Java_com_pov_browser_core_PovCore_resolveAddress` |
| `tools/sbx.sh` | Sinkron repo + build/test di sandbox `vps/abib` |

## Aliran data
1. Saat pertama kali buka atau buat tab baru, tab berisi URL internal `pov://home`; Compose menampilkan `HomePage` (pencarian + "Sering dikunjungi") tanpa membuat WebView. Input kosong di omnibox juga kembali ke beranda.
2. User mengetik di kolom alamat/beranda lalu Go -> `PovCore.resolveAddress(input)` (Rust).
3. Rust mengembalikan URL `http(s)` (skema dipertahankan, host tanpa skema diberi `https://`) atau URL pencarian Google (query di-percent-encode).
4. `BrowserController.navigate(url)` memperbarui tab aktif dan memanggil `WebView.loadUrl(url)` (WebView dibuat saat tab pertama kali meninggalkan beranda).
5. Callback WebView (`onPageStarted`, `onPageFinished`, `doUpdateVisitedHistory`, `onReceivedTitle`, `onProgressChanged`, `onReceivedError`) memperbarui state tab: URL, judul, progress, loading, canGoBack/canGoForward; `onPageFinished` mencatat riwayat + menambah jumlah kunjungan per URL, `onReceivedTitle` memperbarui judul entri riwayat.
6. Multi-tab: tiap tab punya `WebView` sendiri di map `BrowserController`; host `FrameLayout` menampilkan WebView tab aktif. Tab bisa dibuat, ditutup, dipilih dari panel Tab; URL/judul/tab aktif disimpan dan dipulihkan. Tab home lama (`duckduckgo.com`) dimigrasi sekali ke beranda internal saat restore.
7. Unduhan: `DownloadListener` -> `DownloadManager.Request` (nama file aman & unik, cookie + User-Agent diteruskan, tujuan direktori eksternal khusus aplikasi). Panel Unduhan query `DownloadManager`, bisa membuka (URI + `FLAG_GRANT_READ_URI_PERMISSION`) dan menghapus.
8. Riwayat (maks 200, dedupe per URL, plus jumlah kunjungan) dan bookmark disimpan di `SharedPreferences`; bookmark halaman aktif di-toggle dari menu overflow.
9. Navigasi: tombol tiga titik membuka menu berisi Tab baru, Unduhan, Riwayat, Bookmark, dan baris shortcut ikon tanpa teks di bagian bawah menu (pindah tab sebelumnya/berikutnya dengan wrap-around, refresh/stop, bookmark); tombol/gestur sistem via `BackHandler` ke `goBack()` WebView, atau keluar jika tidak ada riwayat.
10. Back Android: jika panel terbuka -> tutup panel; jika tab aktif `canGoBack` -> `goBack()`; selain itu keluar.

## Batas keamanan
- Hanya `http://` dan `https://` yang diterima sebagai URL; input lain jadi query pencarian (termasuk `javascript:`, `file:`, `data:`).
- WebView: `allowFileAccess=false`, `allowContentAccess=false`, `mixedContentMode=MIXED_CONTENT_NEVER_ALLOW`, `safeBrowsingEnabled=true`, `javaScriptCanOpenWindowsAutomatically=false`, `setSupportMultipleWindows=false`, `mediaPlaybackRequiresUserGesture=true`, geolocation mati.
- `usesCleartextTraffic=false` di manifest; izin hanya `INTERNET` (tanpa izin penyimpanan/runtime).
- User-Agent WebView dinormalisasi (hapus penanda `; wv` dan `Version/4.0`) agar situs tidak menganggapnya embedded WebView; tetap memakai versi Chromium dari Android System WebView perangkat.
- Unduhan hanya untuk URL `http(s)`; nama file disanitasi dan dibuat unik; file disimpan di direktori eksternal khusus aplikasi (`Android/data/com.pov.browser/files/Download`).
- Build output (`.so`, APK) tidak di-commit.

## Build
- Semua kompilasi di sandbox `vps/abib` (Ubuntu x86_64, Android SDK 37, JDK 21, NDK r25c).
- `tools/sbx.sh build`: salin repo ke `/home/agent/pov`, `cargo build --release --target aarch64-linux-android`, salin `.so` ke `app/src/main/jniLibs/arm64-v8a/`, `./gradlew :app:assembleRelease` ditandatangani keystore sandbox `/home/agent/pov-release.keystore` (dibuat otomatis bila belum ada), APK di `/home/agent/pov/dist/pov-browser-release.apk`, lalu otomatis disalin ke `/mnt/sdcard/pov-browser-release.apk`.
- Tidak ada toolchain/build di mesin lokal.

## Strategi uji
- Unit test Rust untuk `resolve_address` (`cargo test` di sandbox).
- `cargo clippy -D warnings`, `cargo fmt --check`.
- Build APK release + cek isi APK (`libpov_core.so`).
- Uji runtime di perangkat Android nyata: manual (di luar sandbox) untuk tab, unduhan, riwayat, bookmark, persistensi.
