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
| `app/src/main/java/com/pov/browser/BrowserScreen.kt` | Chrome UI: pill navigasi atas, bottom bar gaya Ardia (tab counter, address pill + load wash, menu, plus), host WebView, panel overlay, back handler |
| `app/src/main/java/com/pov/browser/BrowserController.kt` | State tab, WebView per tab, navigasi, download (`DownloadManager`), riwayat, bookmark, halaman error |
| `app/src/main/java/com/pov/browser/BrowserStore.kt` | Persistensi tab aktif, riwayat, bookmark di `SharedPreferences` (JSON via `org.json`) + migrasi tab home DuckDuckGo lama ke Google |
| `app/src/main/java/com/pov/browser/Panels.kt` | Panel Tab, Unduhan, Riwayat, Bookmark |
| `app/src/main/java/com/pov/browser/core/PovCore.kt` | Deklarasi `external fun resolveAddress` + `System.loadLibrary("pov_core")` |
| `core/src/omnibox.rs` | Pure function `resolve_address(input)` + konstanta homepage/search; unit test |
| `core/src/jni_bridge.rs` | Simbol JNI `Java_com_pov_browser_core_PovCore_resolveAddress` |
| `tools/sbx.sh` | Sinkron repo + build/test di sandbox `vps/abib` |

## Aliran data
1. User mengetik di kolom alamat lalu Go -> `PovCore.resolveAddress(input)` (Rust).
2. Rust mengembalikan URL `http(s)` (skema dipertahankan, host tanpa skema diberi `https://`) atau URL pencarian Google (query di-percent-encode).
3. `BrowserController.navigate(url)` memperbarui tab aktif dan memanggil `WebView.loadUrl(url)`.
4. Callback WebView (`onPageStarted`, `onPageFinished`, `doUpdateVisitedHistory`, `onReceivedTitle`, `onProgressChanged`, `onReceivedError`) memperbarui state tab: URL, judul, progress, loading, canGoBack/canGoForward; `onPageFinished`/`onReceivedTitle` mencatat riwayat.
5. Multi-tab: tiap tab punya `WebView` sendiri di map `BrowserController`; host `FrameLayout` menampilkan WebView tab aktif. Tab bisa dibuat, ditutup, dipilih dari panel Tab; URL/judul/tab aktif disimpan dan dipulihkan. Tab home lama (`duckduckgo.com`) dimigrasi sekali ke Google saat restore.
6. Unduhan: `DownloadListener` -> `DownloadManager.Request` (nama file aman & unik, cookie + User-Agent diteruskan, tujuan direktori eksternal khusus aplikasi). Panel Unduhan query `DownloadManager`, bisa membuka (URI + `FLAG_GRANT_READ_URI_PERMISSION`) dan menghapus.
7. Riwayat (maks 200, dedupe per URL) dan bookmark disimpan di `SharedPreferences`; bookmark halaman aktif di-toggle dari menu overflow.
8. Back Android: jika panel terbuka -> tutup panel; jika tab aktif `canGoBack` -> `goBack()`; selain itu keluar.

## Batas keamanan
- Hanya `http://` dan `https://` yang diterima sebagai URL; input lain jadi query pencarian (termasuk `javascript:`, `file:`, `data:`).
- WebView: `allowFileAccess=false`, `allowContentAccess=false`, `mixedContentMode=MIXED_CONTENT_NEVER_ALLOW`, `safeBrowsingEnabled=true`, `javaScriptCanOpenWindowsAutomatically=false`, `setSupportMultipleWindows=false`, `mediaPlaybackRequiresUserGesture=true`, geolocation mati.
- `usesCleartextTraffic=false` di manifest; izin hanya `INTERNET` (tanpa izin penyimpanan/runtime).
- Unduhan hanya untuk URL `http(s)`; nama file disanitasi dan dibuat unik; file disimpan di direktori eksternal khusus aplikasi (`Android/data/com.pov.browser/files/Download`).
- Build output (`.so`, APK) tidak di-commit.

## Build
- Semua kompilasi di sandbox `vps/abib` (Ubuntu x86_64, Android SDK 37, JDK 21, NDK r25c).
- `tools/sbx.sh build`: salin repo ke `/home/agent/pov`, `cargo build --release --target aarch64-linux-android`, salin `.so` ke `app/src/main/jniLibs/arm64-v8a/`, `./gradlew :app:assembleDebug`, APK di `/home/agent/pov/dist/pov-browser-debug.apk`.
- Tidak ada toolchain/build di mesin lokal.

## Strategi uji
- Unit test Rust untuk `resolve_address` (`cargo test` di sandbox).
- `cargo clippy -D warnings`, `cargo fmt --check`.
- Build APK debug + cek isi APK (`libpov_core.so`).
- Uji runtime di perangkat Android nyata: manual (di luar sandbox) untuk tab, unduhan, riwayat, bookmark, persistensi.
