# Arsitektur Pov Browser

## Ringkasan
Aplikasi Android tunggal (`:app`) dengan engine render Chromium dari Android System WebView. UI Compose mengatur toolbar dan WebView. Logika inti murni (normalisasi alamat) ada di crate Rust `pov-core`, dipanggil lewat JNI.

```mermaid
flowchart LR
  UI[Compose UI<br/>BrowserScreen] -->|loadUrl / goBack / reload| WV[WebView<br/>Chromium]
  UI -->|resolveAddress| JNI[PovCore.kt<br/>System.loadLibrary]
  JNI --> CORE[Rust pov-core<br/>omnibox]
  WV -->|callback URL, progress, error| UI
```

## Modul
| Path | Tanggung jawab |
|---|---|
| `app/src/main/java/com/pov/browser/MainActivity.kt` | Activity, edge-to-edge, pasang Compose |
| `app/src/main/java/com/pov/browser/BrowserScreen.kt` | State browser, toolbar, WebView, WebViewClient/WebChromeClient, back handler, halaman error |
| `app/src/main/java/com/pov/browser/core/PovCore.kt` | Deklarasi `external fun resolveAddress` + `System.loadLibrary("pov_core")` |
| `core/src/omnibox.rs` | Pure function `resolve_address(input)` + konstanta homepage/search; unit test |
| `core/src/jni_bridge.rs` | Simbol JNI `Java_com_pov_browser_core_PovCore_resolveAddress` |
| `tools/sbx.sh` | Sinkron repo + build/test di sandbox `vps/abib` |

## Aliran data
1. User mengetik di kolom alamat lalu Go -> `PovCore.resolveAddress(input)` (Rust).
2. Rust mengembalikan URL `http(s)` (skema dipertahankan, host tanpa skema diberi `https://`) atau URL pencarian DuckDuckGo (query di-percent-encode).
3. UI memanggil `WebView.loadUrl(url)`.
4. Callback WebView (`onPageStarted`, `onPageFinished`, `doUpdateVisitedHistory`, `onProgressChanged`, `onReceivedError`) memperbarui state Compose: alamat, progress, loading, canGoBack/canGoForward.
5. Back Android: jika `canGoBack` -> `goBack()`, selain itu keluar.

## Batas keamanan
- Hanya `http://` dan `https://` yang diterima sebagai URL; input lain jadi query pencarian (termasuk `javascript:`, `file:`, `data:`).
- WebView: `allowFileAccess=false`, `allowContentAccess=false`, `mixedContentMode=MIXED_CONTENT_NEVER_ALLOW`, `safeBrowsingEnabled=true`, `javaScriptCanOpenWindowsAutomatically=false`, `setSupportMultipleWindows=false`, `mediaPlaybackRequiresUserGesture=true`, geolocation mati.
- `usesCleartextTraffic=false` di manifest; izin hanya `INTERNET`.
- Build output (`.so`, APK) tidak di-commit.

## Build
- Semua kompilasi di sandbox `vps/abib` (Ubuntu x86_64, Android SDK 37, JDK 21, NDK r25c).
- `tools/sbx.sh build`: salin repo ke `/home/agent/pov`, `cargo build --release --target aarch64-linux-android`, salin `.so` ke `app/src/main/jniLibs/arm64-v8a/`, `./gradlew :app:assembleDebug`, APK di `/home/agent/pov/dist/pov-browser-debug.apk`.
- Tidak ada toolchain/build di mesin lokal.

## Strategi uji
- Unit test Rust untuk `resolve_address` (`cargo test` di sandbox).
- `cargo clippy -D warnings`, `cargo fmt --check`.
- Build APK debug + cek isi APK (`libpov_core.so`, badging package).
- Uji runtime di perangkat Android nyata: manual (di luar sandbox).
