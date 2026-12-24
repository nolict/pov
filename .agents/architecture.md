# Arsitektur Pov Browser

## Ringkasan
Aplikasi Android tunggal (`:app`) dengan engine render Chromium dari Android System WebView. UI Compose mengatur toolbar, panel (Tab/Unduhan/Riwayat/Bookmark), dan host WebView. `BrowserController` memegang state tab, satu WebView per tab, unduhan via `DownloadManager`, serta riwayat/bookmark; `BrowserStore` mempersistenkan data di `SharedPreferences`. Logika inti murni (normalisasi alamat) ada di crate Rust `pov-core`, dipanggil lewat JNI.

```mermaid
flowchart LR
  UI[Compose UI<br/>BrowserScreen + Panels] -->|navigate / goBack / tab| CTL[BrowserController]
  CTL -->|loadUrl| WV[WebView per tab<br/>Chromium]
  CTL -->|simpan/muat| STORE[BrowserStore<br/>SharedPreferences]
  CTL -->|add/pause/resume| DL[Downloads<br/>antrean + DownloadTask]
  CTL -->|daftar unduhan lama| DM[DownloadManager]
  UI -->|resolveAddress| JNI[PovCore.kt<br/>System.loadLibrary]
  JNI --> CORE[Rust pov-core<br/>omnibox]
  WV -->|callback URL, judul, progress, error, download| CTL
```

## Modul
| Path | Tanggung jawab |
|---|---|
| `app/src/main/java/com/pov/browser/MainActivity.kt` | Activity, edge-to-edge, pasang Compose |
| `app/src/main/java/com/pov/browser/Theme.kt` | Tema Material 3: warna dinamis Android 12+ (terang/gelap ikut sistem), palet bawaan Material 3 di versi lama, typography kustom. Jangan tulis warna tetap; pakai `MaterialTheme.colorScheme`. Pengecualian: 8 warna profil, latar sepia Mode baca, dan hitam di belakang video layar penuh |
| `app/src/main/java/com/pov/browser/BrowserScreen.kt` | Chrome UI: bottom bar overlay gaya Ardia (address pill mentok kiri + load wash, tombol tab baru, tab counter di kanan, digeser via `graphicsLayer` mengikuti IME tanpa me-resize WebView hanya saat address bar diketik; keyboard untuk form halaman menutupi bar), geser address bar ke atas mengecilkan halaman menjadi kartunya di deck dan ke kiri/kanan menggeser halaman ke tab berikutnya/sebelumnya (gerakannya di `TabMotion`), tombol tiga titik membuka bottom sheet `BrowserMenu`, address bar hanya menampilkan favicon + domain saat tidak fokus dan URL penuh (terpilih semua) saat fokus, host WebView, overlay beranda, banner prompt terjemahan di atas bottom bar, bar notifikasi terjemahan di atas halaman (Lihat asli + gear), panel overlay, pemilih bahasa, back handler. |
| `app/src/main/java/com/pov/browser/BrowserMenu.kt` | Bottom sheet menu: kapsul halaman (mundur, maju, gembok + domain, bookmark, muat ulang/berhenti), tile Perlindungan/Terjemahkan/Mode desktop/Unduhan, daftar Tab baru, Riwayat, Bookmark, Adblock, Hapus cache & data situs (dengan konfirmasi; `WebStorageCompat.deleteBrowsingDataForSite` untuk domain beserta subdomainnya, lalu halaman dimuat ulang; baris disembunyikan kalau WebView tidak mendukung) |
| `app/src/main/java/com/pov/browser/StatusBar.kt` | Warna status bar dinamis: mencuplik tepi atas halaman lewat `PixelCopy` setelah halaman digambar (maks sekali per 200 ms); gambar/gradien, beranda, dan panel memakai latar tema; warna ikon mengikuti kecerahan |
| `app/src/main/java/com/pov/browser/HomePage.kt` | Beranda internal (`pov://home`): kolom pencarian/URL + grid "Sering dikunjungi" dari riwayat (urut jumlah kunjungan) |
| `app/src/main/java/com/pov/browser/BrowserController.kt` | State tab (termasuk `desktopMode`), WebView per tab, navigasi, home page internal (`HOME_PAGE = "pov://home"`), penawaran unduhan, riwayat + hitungan kunjungan, bookmark, halaman error, sesi/bridge terjemahan in-page, pengaturan UA dan viewport mode desktop |
| `app/src/main/java/com/pov/browser/Profiles.kt` + `ProfileList.kt` | Daftar profil, profil aktif, profil WebView (`ProfileStore`) di baliknya, penghapusan profil, dan cookie profil untuk unduhan. `ProfileList` adalah logika murni yang diuji unit test |
| `app/src/main/java/com/pov/browser/ProfileUi.kt` | `BrowserApp` (satu `BrowserScreen` per profil + penutup saat pindah), avatar, daftar profil, dialog tambah/ubah/hapus |
| `app/src/main/java/com/pov/browser/Suggestions.kt` | Logika murni saran address bar: peringkat riwayat dan bookmark, isi otomatis, tanpa baris kembar; diuji unit test |
| `app/src/main/java/com/pov/browser/GoogleSuggestions.kt` + `SuggestionUi.kt` | Saran dari Google (sakelar di `pov_settings`) dan daftar saran di atas address bar |
| `app/src/main/java/com/pov/browser/Reader.kt` + `ReaderUi.kt` | Mode baca: ambil artikel dengan Readability (`assets/reader/`), susun halamannya, tampilkan, dan simpan pengaturannya di `pov_settings` |
| `app/src/main/java/com/pov/browser/PageLinks.kt` | Salin dan bagikan link halaman, dan tawaran link dari clipboard |
| `app/src/main/java/com/pov/browser/BrowserStore.kt` | Persistensi tab aktif (termasuk flag mode desktop), riwayat (termasuk jumlah kunjungan), bookmark, bahasa target terjemahan di `SharedPreferences` (JSON via `org.json`) + migrasi tab home DuckDuckGo lama ke beranda internal |
| `app/src/main/java/com/pov/browser/TabMotion.kt` | State dan pegas semua gerakan antara halaman, deck tab, dan tab tetangga; layer dibaca saat draw supaya tidak ada recomposition per frame |
| `app/src/main/java/com/pov/browser/Panels.kt` | Panel Tab (deck stack ala Ardia: kartu preview tertumpuk horizontal dengan geometri proporsional layar, header favicon/judul/tutup di atas kartu, geser horizontal dengan momentum yang selalu berhenti di satu kartu, geser atas tutup tab, geser bawah pin/unpin tab, menutup satu atau semua tab bisa dibatalkan selama 6 detik (tab disematkan tidak ikut "Tutup semua"; tab yang kembali dimuat ulang), thumbnail WebView, bar bawah: Tutup semua, Tab baru, jumlah tab yang diketuk untuk kembali ke halaman), Riwayat, Bookmark |
| `app/src/main/java/com/pov/browser/Translation.kt` | Daftar bahasa Google Translate statis, normalisasi/deteksi bahasa lokal, label bahasa, klien HTTP batch `clients5.google.com`, skrip JS pengumpul text node + deteksi halaman, parser payload/response |
| `app/src/main/java/com/pov/browser/TranslationUi.kt` | Banner prompt/status terjemahan di atas bottom bar, bar notifikasi atas "Diterjemahkan ke ..." dengan tombol "Lihat asli" dan gear, panel pemilih bahasa dengan pencarian |
| `app/src/main/java/com/pov/browser/DownloadPanels.kt` | Panel Unduhan, pengaturan unduhan, lembar konfirmasi |
| `app/src/main/java/com/pov/browser/download/` | Mesin unduh tersegmentasi, antrean, penyimpanan state, host latar belakang |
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
7. Unduhan: `DownloadListener` -> lembar konfirmasi (`DownloadSheet`) -> antrean `Downloads` -> `DownloadTask`. Lihat bagian Unduhan.
8. Riwayat (maks 200, dedupe per URL, plus jumlah kunjungan) dan bookmark disimpan di `SharedPreferences`; bookmark halaman aktif di-toggle dari menu overflow.
9. Navigasi: tombol tiga titik membuka bottom sheet menu (`BrowserMenu.kt`). Gembok dan perlindungan situs ada di sheet ini, bukan di address bar; tombol/gestur sistem via `BackHandler` ke `goBack()` WebView, atau keluar jika tidak ada riwayat.
10. Back Android: jika video layar penuh -> keluar dari layar penuh; jika panel atau deck tab terbuka -> tutup panel/deck; jika tab aktif `canGoBack` -> `goBack()`; selain itu keluar.
11. Terjemahan: `onPageFinished` menjalankan JS deteksi lokal (`document.documentElement.lang` + sample teks). Jika bahasa beda dari target, state tab menjadi `OFFERED` dan banner prompt muncul. Menekan "Terjemahkan" dari banner atau menu langsung memanggil `translateActiveTab()` dengan target aktif (default locale perangkat) tanpa membuka pemilih bahasa. `translateActiveTab` membuat sesi UUID, lalu JS mengumpulkan text node (maks 2000 node / 80.000 karakter) dan membaginya per batch. Awalnya hanya batch yang terlihat di viewport (+ margin 300px) yang dikirim lewat `PovTranslate.submitBatch`; `scroll`/`resize` memicu scan ulang untuk batch berikutnya. `BrowserController` memvalidasi sesi, menjalankan request POST ke Google Translate di executor 3 thread, lalu mengaplikasikan hasil lewat `applyBatch`; state menjadi `TRANSLATED` setelah batch pertama berhasil. Setelah `TRANSLATED`, banner bawah hilang dan bar notifikasi muncul di atas halaman dengan teks "Diterjemahkan ke <bahasa>", tombol "Lihat asli" (`restore`), dan gear yang membuka pemilih bahasa dengan pencarian; memilih bahasa dari gear langsung menerjemahkan ulang ke bahasa itu. Navigasi atau perubahan URL SPA mereset sesi dan state.
12. Mode desktop: toggle di menu mengubah `desktopMode` tab aktif dan menyimpannya bersama tab. `applyDesktopMode` mengganti UA menjadi Chrome desktop dengan versi Chromium dari WebView serta menyalakan `useWideViewPort`/`loadWithOverviewMode`; halaman `http(s)` langsung di-reload. Saat halaman mulai tampil dan selesai dimuat, `DESKTOP_MODE_JS` dipanggil untuk memaksa meta viewport `width=1280`, `html { min-width: 1280px }`, serta override `navigator.platform`, `maxTouchPoints`, dan `userAgentData`. Tab baru selalu mulai mobile; tab restore memakai flag tersimpan.
13. Video layar penuh: `onShowCustomView` menaruh view video di atas seluruh UI, menyembunyikan system bar, dan mengunci orientasi landscape (video potret seperti Shorts tetap mengikuti orientasi saat itu). Back, pindah tab, atau `onHideCustomView` mengembalikan semuanya. Layar tetap menyala selama video diputar (bawaan WebView) dan selama layar penuh, termasuk saat dijeda.
14. Halaman tampil sampai tepi bawah layar, di belakang kapsul address bar. `pageInsetJs` memberi ruang di akhir halaman dan menaikkan elemen `fixed`/`sticky` yang menempel di bawah agar tidak tertutup kapsul; overlay setinggi layar dan isi iframe tidak digeser.
15. Gerakan tab: semua animasi tanpa pantulan, memakai kecepatan jari saat dilepas, dan bisa disela. Memasang WebView memblokir main thread, jadi tab baru dipasang setelah gerakan berhenti; sampai halaman tergambar, gambar terakhir tab (atau ikon + nama) menutupinya. Selama deck terbuka (`deckOpen`) WebView tab aktif tidak diganti. Gambar tab hanya di memori, tidak disimpan. Di ujung daftar gerakan menahan seperti karet. Target: paling banyak 5% frame terlambat pada 120 Hz dengan 10 tab, diukur pada build non-debug.
16. Profil: tiap profil punya profil WebView sendiri (login, cookie, cache, penyimpanan situs, service worker), file `pov_browser_<id>` (tab, riwayat, bookmark, bahasa terjemahan), dan folder ikon situs sendiri. Adblock, daftar unduhan, dan izin aplikasi luar dipakai bersama. Hanya satu profil hidup: pindah profil membuang `BrowserController` lama dan membuat yang baru. Unduhan menyimpan `profileId` dan memakai cookie profil itu. `ProfileStore` hanya boleh dipanggil di main thread, dan WebView menolak menghapus profil yang sudah dimuat; karena itu data dikosongkan saat itu juga dan profilnya dihapus saat proses berikutnya mulai (`pending_deletes`). Id profil tidak pernah dipakai ulang. WebView tanpa `MULTI_PROFILE` memakai profil `Default` dan fiturnya disembunyikan. Saat pertama kali naik ke versi ini, data dari sebelum ada profil dihapus sekali (`legacy_wiped`). Profil memisahkan data, bukan menguncinya.
17. Saran address bar: baris pertama selalu sama dengan yang dibuka tombol Go. Riwayat (maksimal 1.000 halaman per profil) diindeks di background saat address bar dibuka, lalu dicocokkan tiap ketikan. Teks yang diketik dikirim ke Google setelah jeda 90 ms, tanpa cookie dan tanpa model HP; teks yang berisi `/` atau lebih dari 100 karakter tidak dikirim. Sakelarnya berlaku untuk semua profil. Kalau Google tidak bisa dihubungi, saran riwayat tetap tampil. Kolom di beranda hanya tombol yang memfokuskan address bar.
18. Mode baca: Readability berjalan pada salinan DOM halaman, jadi halaman asli tidak berubah. Hasilnya berasal dari situs dan tidak dipercaya: ditampilkan di WebView terpisah tanpa JavaScript, dengan CSP `default-src 'none'` sebagai elemen pertama di `<head>`, dan navigasi hanya lewat ketukan ke http/https. File di `assets/reader/` adalah salinan asli Mozilla 0.6.0 (Apache 2.0); jangan diubah.
19. Clipboard: aplikasi hanya menanyakan ke sistem apakah isinya link (Android 12 ke atas). Isinya baru dibaca saat baris tawaran diketuk. Di bawah Android 12 isinya diperiksa langsung karena sistem tidak punya penanda itu.

## Pemblokiran iklan
Target: setara Brave Shields. Mesin `adblock-rust` (crate resmi Brave), katalog dan resource dari Brave.

- **Daftar filter:** semua daftar di `assets/adblock/catalog.json` selalu aktif; tidak ada toggle per daftar. `lists/pov.txt` adalah daftar milik Pov sendiri (tanpa `url`, tidak diunduh); naikkan `version` katalog tiap kali isinya berubah agar cache mesin dibuat ulang. `trusted: true` = `permission_mask: 1` di Brave (boleh memakai scriptlet `trusted-*`); ABPindo dan daftar kustom tidak trusted. Direktif `!#if` dievaluasi di `core/src/adblock.rs` untuk Chromium Android.
- **Jaringan:** `BrowserController.filterRequest` memeriksa subresource tab dan service worker. Tipe yang ambigu dikirim sebagai beberapa kandidat; exception pada salah satu kandidat menang. Respons blokir: `403` kosong. WebView tidak menegakkan CORP pada respons cegatan, sehingga fetch `no-cors` akan dianggap sukses; karena itu `content.js` menggagalkan `fetch`/XHR yang diblokir seperti network error di Brave. `$redirect` disajikan dari `resources.json`. `$removeparam` hanya untuk navigasi utama. Navigasi lintas situs yang cocok aturan `$popup`/`$document` dibatalkan.
- **Popup:** multi-window aktif supaya `window.open` tidak menimpa tab. Tanpa gestur ditolak; dengan gestur, WebView sementara menunggu URL lalu `PopupPolicy` memutuskan: tautan yang diketuk atau situs yang sama dibuka di tab baru, cocok filter dibuang, sisanya ditahan dengan tombol "Buka". Situs yang dikecualikan tidak dibatasi.
- **Tautan aplikasi (`external/`):** `intent:`, `market:`, `tel:` dan skema lain, dari halaman maupun iframe, selalu dibatalkan sehingga halaman tetap utuh. Hanya aplikasi di daftar pengguna yang dibuka langsung, dan hanya setelah ketukan; aplikasi lain ditahan dengan tombol "Buka", tanpa ketukan dibuang diam-diam. Tautan web ke situs lain (misalnya video YouTube) juga dibuka di aplikasi yang diizinkan, kecuali aplikasi itu browser. Intent dibangun ulang: tanpa component, selector, extras, atau izin URI. Berlaku walau adblock mati.
- **Content script** (`assets/adblock/js/`, document start, semua frame): `procedural.js` (filter prosedural, turunan brave-core, MPL-2.0), `countdown.js`, `content.js` (CSS via `adoptedStyleSheets`, aturan generik class/id, `$csp` via meta, WebSocket). Data diambil lewat `AdblockBridge`, objek JS bernama acak yang dihapus dari `window` sebelum script halaman berjalan dan hanya menyediakan pencarian filter.
- **Tipe request:** WebView tidak memberi tahu tipe aslinya. `POST` tanpa petunjuk dianggap `xmlhttprequest`, bukan `ping`: `*$ping,third-party` di EasyPrivacy akan memblokir semua `POST` lintas situs, termasuk aliran video YouTube. Hanya request ber-header `Ping-To` yang dianggap `ping`.
- **Scriptlet:** dibungkus `scriptletGlobals` seperti Brave (tanpa itu scriptlet yang memakai `safeSelf()` gagal). Dijalankan oleh `content.js` dan didaftarkan per origin agar tetap jalan di halaman ber-CSP ketat; penanda per dokumen mencegah eksekusi ganda.
- **Skip countdown:** timer yang membuat angka di elemen bernuansa "tunggu" berkurang satu dipercepat. Jam, promo, kuis, OTP, dan pembayaran dikecualikan. Hanya hitung mundur sisi klien; waktu tunggu yang divalidasi server tetap berlaku.
- **Belum setara Brave:** CNAME uncloaking, `$removeparam` pada subresource, dan farbling tidak tersedia lewat API WebView.

## Unduhan
Latar belakang pilihan: `.agents/research/adm-download.md`.
- **`SegmentPlan`/`DownloadTask`** (JVM murni, diuji dengan server HTTP lokal): request pertama `Range: bytes=0-`. Bila server menjawab `206` dengan validator kuat dan file >= 2 MiB, dibuka 4 koneksi, lalu 8 dan 16 selama tiap kenaikan menambah kecepatan >= 15%; kalau tidak, kembali ke jumlah sebelumnya. Tidak ada pengaturan manual. Koneksi yang selesai mengambil separuh segmen terbesar (minimal 1 MiB). Tanpa `Range`, tanpa validator kuat, atau ukuran tidak diketahui: satu koneksi.
- **Penyambungan** hanya dengan `If-Range` (ETag kuat, atau `Last-Modified` >= 60 detik lebih tua dari `Date`). File berubah atau tidak bisa dibuktikan sama: mulai dari nol. Balasan HTML untuk file non-HTML dianggap tautan kedaluwarsa, file parsial dipertahankan.
- **Error:** 5 kali percobaan per segmen dengan backoff dan `Retry-After`; koneksi tambahan yang ditolak dilepas dan sisanya melanjutkan. Jaringan hilang = menunggu, bukan gagal.
- **`Downloads`** (singleton per proses): 1-5 file bersamaan (default 3), "Hanya Wi-Fi", state di `files/downloads.json` tiap 5 detik setelah data di-flush.
- **File:** parsial di `Android/data/com.pov.browser/files/partial/<id>`, lalu disalin ke `Download` publik (MediaStore di API 29+, path langsung di API 26-28). Butuh ruang 2x ukuran file.
- **`DownloadKeepAlive`:** user-initiated data transfer job di API 34+, foreground service `dataSync` di bawahnya. Bila proses mati saat job aktif, sistem menjalankan job lagi dan unduhan lanjut sendiri; setelah reboot pengguna menekan "Lanjutkan".
- Unduhan `blob:`/`data:` belum didukung. Unduhan `DownloadManager` lama tetap tampil di panel.

## Batas keamanan
- Hanya `http://` dan `https://` yang diterima sebagai URL; input lain jadi query pencarian (termasuk `javascript:`, `file:`, `data:`).
- WebView: `allowFileAccess=false`, `allowContentAccess=false`, `mixedContentMode=MIXED_CONTENT_NEVER_ALLOW`, `safeBrowsingEnabled=true`, `javaScriptCanOpenWindowsAutomatically=false`, `setSupportMultipleWindows=true` (lihat Popup), `mediaPlaybackRequiresUserGesture=true`, geolocation mati.
- User-Agent WebView dinormalisasi (hapus penanda `; wv` dan `Version/4.0`) agar situs tidak menganggapnya embedded WebView; tetap memakai versi Chromium dari Android System WebView perangkat. Mode desktop mengganti UA dan viewport serta menjalankan override JS terbatas (`navigator.platform`, `maxTouchPoints`, `userAgentData`, meta viewport); header/client hints sisi server tetap tidak diubah dan batas keamanan WebView lainnya tidak berubah.
- Bridge JS `PovTranslate` hanya mengekspos `submitBatch`/`noText` dengan validasi sesi UUID; tidak ada akses file/context. Deteksi bahasa berjalan lokal tanpa network; teks halaman baru dikirim ke Google setelah user menekan tombol terjemahkan. Endpoint Google tidak resmi dan bisa berubah atau kena limit.
- `usesCleartextTraffic=false` di manifest; izin: `INTERNET`, `ACCESS_NETWORK_STATE`, `RUN_USER_INITIATED_JOBS`, `FOREGROUND_SERVICE(_DATA_SYNC)`, serta izin runtime `POST_NOTIFICATIONS` (API 33+) dan `WRITE_EXTERNAL_STORAGE` (API 26-28 saja).
- Unduhan selalu butuh konfirmasi, hanya lewat HTTPS (juga di tiap redirect), dan nama file disanitasi. Cookie dibaca ulang dari `CookieManager` per host untuk tiap request dan tidak disimpan di state unduhan; Referer lintas situs hanya berisi origin.
- Build output (`.so`, APK) tidak di-commit.

## Build
- Semua kompilasi di sandbox `vps/abib` (Ubuntu x86_64, Android SDK 37, JDK 21, NDK r25c).
- `tools/sbx.sh build`: salin repo ke `/home/agent/pov`, `cargo build --release --target aarch64-linux-android`, salin `.so` ke `app/src/main/jniLibs/arm64-v8a/`, `./gradlew :app:assembleRelease` ditandatangani keystore sandbox `/home/agent/pov-release.keystore` (dibuat otomatis bila belum ada), APK di `/home/agent/pov/dist/pov-browser-release.apk`, lalu otomatis disalin ke `/mnt/sdcard/pov-browser-release.apk`.
- Tidak ada toolchain/build di mesin lokal.

## Strategi uji
- Unit test Rust untuk `resolve_address` (`cargo test` di sandbox).
- `cargo clippy -D warnings`, `cargo fmt --check`.
- Build APK release + cek isi APK (`libpov_core.so`).
- Uji runtime di perangkat Android nyata: manual (di luar sandbox) untuk tab, unduhan, riwayat, bookmark, persistensi, terjemahan (prompt, pilih bahasa, toggle asli, kegagalan jaringan), dan mode desktop (toggle + reload + restore tab).
