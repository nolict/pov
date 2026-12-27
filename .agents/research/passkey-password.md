# Riset: passkey dan simpan kata sandi (Brave, WebView, dan Pov)

Tanggal akses sumber: 2026-12-27. Kode Chromium, Brave, DuckDuckGo, dan Bitwarden dibaca dari branch utama pada tanggal itu. Tidak ada yang diuji di perangkat.

Label yang dipakai:
- **[Kode]**: dibaca langsung dari source.
- **[Dok]**: pernyataan dokumentasi resmi.
- **[Inferensi]**: kesimpulan kami dari kode atau dokumen, bukan pernyataan pemiliknya.

## Jawaban singkat

| Fitur | Bisa di Pov? | Syarat penentu |
|---|---|---|
| Passkey lewat Google Password Manager (GPM) | **Belum. Bisa setelah disetujui Google** | `com.pov.browser` + SHA-256 sertifikat rilis harus masuk daftar browser tepercaya Google. Hari ini belum ada |
| Passkey lewat Bitwarden | **Bisa, Android 14+, dengan persetujuan pengguna** | Bitwarden punya daftar tepercaya buatan pengguna sendiri. Alurnya belum diuji dengan Pov |
| Passkey conditional UI (saran passkey di kolom login) | **Tidak didukung WebView** | WebView menolak `mediation: "conditional"` dengan `NotSupportedError` |
| Simpan dan isi kata sandi lewat layanan autofill Android | **Bisa, usaha paling kecil** | WebView sudah mengirim domain dan kolom. Hasilnya bergantung pada layanan pilihan pengguna |
| Penyimpan kata sandi bawaan Pov | **Bisa, usaha besar** | Tidak butuh izin pihak lain. Semua risiko keamanan jadi tanggung jawab Pov |

- Brave adalah fork Chromium. Passkey dan pengelola kata sandinya berasal dari kode Chromium yang **tidak ada** di WebView, jadi cara Brave tidak bisa disalin.
- Acuan yang tepat adalah **DuckDuckGo Android**: sama-sama WebView. Mereka memakai `WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER`, terdaftar di daftar Google, dan membuat penyimpan kata sandi sendiri.
- Commit `d7a64b7` (sudah di-revert) secara teknis memakai API yang benar: izin `CREDENTIAL_MANAGER_SET_ORIGIN` dan `FOR_BROWSER`. Yang kurang adalah pendaftaran di Google, bukan kode. [Inferensi]

## 1. Brave Android: kata sandi

### Tempat simpan dan enkripsi

- Chrome Android sekarang tidak lagi menyimpan kata sandi di database sendiri. Bila backend Google tersedia, ia memakai `PasswordStoreAndroidLocalBackend` atau `PasswordStoreAndroidAccountBackend`; bila tidak, `PasswordStoreEmptyBackend`. [Kode] ([password_store_backend_factory.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/chrome/browser/password_manager/factories/password_store_backend_factory.cc))
- Brave mengganti fungsi itu. Di Android ia membuat `LoginDatabase` dan `PasswordStoreBuiltInBackend`, yaitu jalur yang dipakai Chromium desktop. Jadi Google Password Manager dan UPM tidak dipakai sebagai tempat simpan. [Kode] ([override Brave](https://github.com/brave/brave-core/blob/master/chromium_src/chrome/browser/password_manager/factories/password_store_backend_factory.cc))
- Komentar Brave: "Upstream Android uses the GMS-backed password manager and doesn't compile this file." ([password_store_built_in_backend.cc](https://github.com/brave/brave-core/blob/master/chromium_src/components/password_manager/core/browser/password_store/password_store_built_in_backend.cc))
- Pengaturannya juga diganti ke `PasswordManagerSettingsServiceImpl`, kelas yang dipakai desktop. ([override](https://github.com/brave/brave-core/blob/master/chromium_src/chrome/browser/password_manager/factories/password_manager_settings_service_factory.cc))
- Nilai kata sandi dienkripsi dengan OSCrypt sebelum masuk kolom database. [Kode] ([login_database.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/password_manager/core/browser/password_store/login_database.cc))
- Di Android, satu-satunya penyedia kunci OSCrypt adalah `PosixKeyProvider`: AES-128-CBC dengan **kunci tetap di source** (`key = "peanuts", salt = "saltysalt"`, 1 iterasi). [Kode] ([posix_key_provider.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/os_crypt/async/browser/posix_key_provider.cc), [pemasangan di browser_process_impl.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/chrome/browser/browser_process_impl.cc))
- [Inferensi] Perlindungan nyata di Brave Android berasal dari sandbox aplikasi dan enkripsi perangkat, bukan dari enkripsi kolom. Kami tidak menemukan override Brave untuk penyedia kunci ini, tetapi itu hanya hasil pencarian kode. Pov yang memakai Android Keystore akan lebih kuat di titik ini.

### Simpan, perbarui, jangan pernah

- Setelah login dinilai berhasil, `PasswordManager` memutuskan: pembaruan **selalu** ditanya, login baru ditanya, kata sandi hasil generator disimpan tanpa bertanya. [Kode] ([password_manager.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/password_manager/core/browser/password_manager.cc), `ShouldPromptUserToSavePassword`)
- "Jangan pernah" memanggil `OnNeverClicked()` lalu `Blocklist()`. ([password_form_manager.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/password_manager/core/browser/password_form_manager.cc)) Situsnya disimpan sebagai baris di tabel `logins` yang sama dengan `blacklisted_by_user = 1`. ([login_database.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/password_manager/core/browser/password_store/login_database.cc))
- Penutupan dialog dihitung per situs dan username (`dismissal_count`). ([interactions_stats.h](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/password_manager/core/browser/password_store/interactions_stats.h))
- Brave punya sakelar yang mematikan saran isi, isi otomatis saat halaman dimuat, dan dialog simpan. Di jendela privat dan Tor, pengelola kata sandi mati kecuali pengguna mengizinkan. ([chrome_password_manager_client.cc](https://github.com/brave/brave-core/blob/master/chromium_src/chrome/browser/password_manager/chrome_password_manager_client.cc))

### Sinkronisasi dan pengelola pihak ketiga

- Brave punya kode untuk memindahkan kata sandi dari account store ke profile store "which becomes the synced store under the flag". ([migrasi](https://github.com/brave/brave-core/blob/master/browser/password_manager/android/brave_account_to_profile_password_migration.h)) Status flag itu di rilis tidak kami cek.
- Chromium punya pilihan "Autofill using another service". Bila aktif, pengisian diserahkan ke framework autofill Android. ([blog Android](https://android-developers.googleblog.com/2024/10/chrome-3p-autofill-services.html))
- Brave menyamakan layanan Google dengan pihak ketiga: "Google's Autofill with Google (AWG) service should be treated like any other third-party autofill provider (e.g., 1Password, Bitwarden)". ([BraveAutofillClientProviderUtils.java](https://github.com/brave/brave-core/blob/master/browser/autofill/android/java/src/org/chromium/chrome/browser/autofill/BraveAutofillClientProviderUtils.java))
- Brave juga mendaftarkan `AutofillService` sendiri. ([AndroidManifest.xml](https://github.com/brave/brave-core/blob/master/android/java/AndroidManifest.xml)) Cakupannya tidak kami telusuri.

## 2. Brave Android: passkey

1. `navigator.credentials` sampai ke `AuthenticatorImpl`, lalu `Fido2CredentialRequest`. Origin dan RP ID diperiksa dulu di proses browser lewat `performGetAssertionWebAuthSecurityChecks` atau `performMakeCredentialWebAuthSecurityChecks`. [Kode] ([Fido2CredentialRequest.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/webauthn/android/java/src/org/chromium/components/webauthn/Fido2CredentialRequest.java))
2. Browser menyusun `clientDataJSON` sendiri dengan origin halaman, lalu mengirim **hash**-nya. Mode `APP` tidak melakukan ini. (file yang sama)
3. Mode menentukan jalurnya: `CHROME` bila pengelola bawaan dipakai, `CHROME_3PP_ENABLED` bila layanan lain dipilih. ([ChromeAuthenticatorFactory.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/chrome/browser/webauthn/android/java/src/org/chromium/chrome/browser/webauthn/ChromeAuthenticatorFactory.java)) Brave hanya mengganti cara mengecek pilihan itu. ([patch Brave](https://github.com/brave/brave-core/blob/master/patches/chrome-browser-webauthn-android-java-src-org-chromium-chrome-browser-webauthn-ChromeAuthenticatorFactory.java.patch))
4. Android 14+: Credential Manager. Sebelum itu: API GMS `Fido.FIDO2_PRIVILEGED_API`. Di Android 14+ keduanya bisa jalan berdampingan (`PARALLEL_WITH_FIDO_2`). ([CredManSupportProvider.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/webauthn/android/java/src/org/chromium/components/webauthn/cred_man/CredManSupportProvider.java), [Fido2ApiCall.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/webauthn/android/java/src/org/chromium/components/webauthn/Fido2ApiCall.java))
5. Izin di manifest Chromium: `CREDENTIAL_MANAGER_SET_ORIGIN`, `..._SET_ALLOWED_PROVIDERS`, dan `..._QUERY_CANDIDATE_CREDENTIALS`. ([AndroidManifest.xml](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/chrome/android/java/AndroidManifest.xml))
6. Conditional UI: Chromium mengambil daftar passkey lebih dulu (`startPrefetchRequest` atau `GmsCoreGetCredentialsHelper`), lalu menampilkannya di UI browser. Ini hanya tersedia untuk mode Chrome. (Fido2CredentialRequest.java)
7. `com.brave.browser`, `_beta`, dan `_nightly` ada di daftar Google. ([apps.json](https://www.gstatic.com/gpm-passkeys-privileged-apps/apps.json))

## 3. Passkey di WebView

### Tiga nilai `setWebAuthenticationSupport`

| Nilai | Arti | Berguna untuk Pov? |
|---|---|---|
| `NONE` (0) | Default. WebAuthn mati | Kondisi Pov sekarang |
| `FOR_APP` (1) | "for the app in which the WebView is embedded", butuh Digital Asset Links | **Tidak** |
| `FOR_BROWSER` (2) | "allows apps to make WebAuthn calls for any website" | Ya, satu-satunya yang cocok |

Sumber: [WebSettingsCompat](https://developer.android.com/reference/androidx/webkit/WebSettingsCompat), ada sejak androidx.webkit 1.12.0. Pov memakai 1.18.0, jadi tidak perlu naik versi.

`FOR_APP` tidak membantu browser umum. Dokumentasi: "it works only when you control the relying party" dan server menerima origin `android:apk-key-hash:...`, bukan origin situs. [Dok] ([passkey architecture](https://developer.android.com/identity/passkeys/architecture)) Setiap situs harus memasang `assetlinks.json` untuk Pov.

### Syarat `FOR_BROWSER`

- **Izin:** `CREDENTIAL_MANAGER_SET_ORIGIN`, tingkat proteksi `normal`. Cukup ditulis di manifest, tanpa dialog. [Kode] ([AOSP AndroidManifest.xml](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/res/AndroidManifest.xml)) Izin ini bukan bukti kepercayaan; penyedia kredensial tetap memutuskan sendiri.
- Sistem memeriksa izin itu setiap kali origin diisi. ([CredentialManagerService.java](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/credentials/java/com/android/server/credentials/CredentialManagerService.java))
- **Versi Android:** origin "only effective in API levels 34 (Android 14) and higher". [Dok] ([privileged apps](https://developer.android.com/identity/sign-in/privileged-apps))
- **Android 8 sampai 13:** kode WebView memakai API FIDO2 privileged milik GMS. [Kode] (Fido2CredentialRequest.java, WebauthnModeProvider.java) Apakah GMS menerima browser yang tidak terdaftar di jalur ini **tidak terkonfirmasi**.
- **Versi WebView:** tidak ada angka minimum resmi yang kami temukan. Fitur ini diaktifkan lagi untuk build non-dev di commit saat main bernomor versi 131. ([commit](https://chromium.googlesource.com/chromium/src/+/493026526b46ae45bbcda5b8ed93ef1e1f47d250)) [Inferensi] Kira-kira WebView 131+. Pakai `WebViewFeature.isFeatureSupported(WEB_AUTHENTICATION)`, jangan cek angka.
- Dokumentasi juga meminta dependency `androidx.credentials`. ([WebView guide](https://developer.android.com/identity/sign-in/credential-manager-webview)) Kode WebView memanggil `CredentialManager` milik sistem langsung, jadi di Android 14+ dependency itu tampaknya tidak perlu. [Inferensi, belum diuji]

### Conditional UI: tidak didukung

- Dokumentasi (diperbarui 2026-12-23): "The WebKit library doesn't support mediation:\"conditional\" requests." ([WebView guide](https://developer.android.com/identity/sign-in/credential-manager-webview))
- Kode: untuk mode selain Chrome, permintaan `CONDITIONAL` langsung dibalas `NOT_IMPLEMENTED`. ([Fido2CredentialRequest.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/webauthn/android/java/src/org/chromium/components/webauthn/Fido2CredentialRequest.java)) Di JavaScript menjadi `NotSupportedError` "Not implemented". ([authentication_credentials_container.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/third_party/blink/renderer/modules/credentialmanagement/authentication_credentials_container.cc))
- `isConditionalMediationAvailable()` mengembalikan `false` di WebView. ([AuthenticatorImpl.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/webauthn/android/java/src/org/chromium/components/webauthn/AuthenticatorImpl.java)) Situs yang mengecek dulu akan menampilkan tombol passkey biasa, dan itu berfungsi.
- Commit `f164318` (sudah di-revert) memalsukan nilai itu menjadi `true` lalu menunda permintaan sampai klik ganda. Akibatnya situs bisa menyembunyikan jalur yang sebenarnya berfungsi. Sebaiknya jangan diulang. [Inferensi]
- DuckDuckGo punya skrip `autofill-passkeys.js` yang mencegat permintaan conditional, membiarkan sisi native memilih passkey, lalu menjalankan permintaan biasa. Di daftar fitur, skrip itu hanya untuk Windows, bukan Android. [Kode] ([autofill-passkeys.js](https://github.com/duckduckgo/content-scope-scripts/blob/main/injected/src/features/autofill-passkeys.js), [features.js](https://github.com/duckduckgo/content-scope-scripts/blob/main/injected/src/features.js))

### Saat mode `NONE`

WebView mengirim `disable_webauthn = true` ke mesin web. ([aw_settings.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/android_webview/browser/aw_settings.cc)) [Inferensi] `PublicKeyCredential` tidak tersedia, sehingga situs yang mengecek fitur akan menawarkan cara login lain.

## 4. Daftar browser tepercaya (penentu kelayakan)

### Cara kerjanya

- Penyedia memanggil `CallingAppInfo.getOrigin(privilegedAllowlist)`. Origin hanya dikembalikan bila **nama paket dan SHA-256 sertifikat** cocok. Bila origin diisi tetapi tidak cocok, hasilnya `IllegalStateException`. [Dok] ([CallingAppInfo](https://developer.android.com/reference/androidx/credentials/provider/CallingAppInfo))
- "Google Password Manager uses an openly-available allowlist". Penyedia lain boleh memakai daftar itu atau daftar sendiri: "It is up to the provider to select which list is used." [Dok] ([credential provider](https://developer.android.com/identity/sign-in/credential-provider))

### Isi daftar Google hari ini

- Lokasi: [gstatic.com/gpm-passkeys-privileged-apps/apps.json](https://www.gstatic.com/gpm-passkeys-privileged-apps/apps.json). Isinya 82 entri.
- **`com.pov.browser` tidak ada.**
- DuckDuckGo, browser berbasis WebView, ada. Jadi memakai WebView bukan penghalang.
- Ada juga nama yang bukan dari vendor besar, misalnya `io.github.jqssun.helium` dan `org.barebrowser`. Kami tidak tahu alasan masing-masing diterima.

### Cara mendaftar

- [Formulir Google](https://docs.google.com/forms/d/e/1FAIpQLScRuk9tTg0QPfSWl9SbpbIorX8xx2FCXlmoUYftCX2MxG4qyg/viewform), ditautkan dari [halaman privileged apps](https://developer.android.com/identity/sign-in/privileged-apps). Kami hanya membacanya, tidak mengirim apa pun.
- Perkiraan balasan: "usually less than 10 business days". Bisa lebih lama bila ada pertanyaan lanjutan.
- Yang diminta: nama app, **tautan Play Store atau APK yang bisa diunduh**, nama paket, SHA-256 kunci tanda tangan, nama organisasi dan kontak, **tautan Privacy Policy serta Terms and Conditions**, nama dan peran pengisi, jenis app, alasan butuh akses, praktik privasi, dan praktik keamanan data.
- **Kriteria penerimaan tidak ditulis.** GitHub Releases tampaknya memenuhi syarat tautan APK [Inferensi].
- Persetujuan terikat ke sertifikat. Kunci rilis yang berganti atau hilang berarti daftar ulang. Build debug butuh fingerprint sendiri. DuckDuckGo mematikan passkey di build F-Droid karena alasan ini: "F-Droid signs with its own key". ([WebViewPasskeyInitializer.kt](https://github.com/duckduckgo/Android/blob/develop/app/src/main/java/com/duckduckgo/app/browser/webauthn/WebViewPasskeyInitializer.kt))

### Penyedia lain

| Penyedia | Daftar | Pengguna bisa mempercayai Pov sendiri? | Sumber |
|---|---|---|---|
| Google Password Manager | Daftar Google | Tidak ada cara yang terdokumentasi | [Dok](https://developer.android.com/identity/sign-in/credential-provider) |
| Bitwarden | Salinan daftar Google, daftar komunitas (9 app), lalu daftar buatan pengguna | **Ya** | [OriginManagerImpl.kt](https://github.com/bitwarden/android/blob/main/app/src/main/kotlin/com/x8bit/bitwarden/data/credentials/manager/OriginManagerImpl.kt) |
| Samsung Pass | "only works with Samsung Internet and other supported apps"; daftarnya tidak dipublikasikan | Tidak ditemukan | [Samsung](https://www.samsung.com/au/support/apps-services/how-to-create-and-use-a-passkey-in-samsung-pass/) |
| 1Password | Tidak terkonfirmasi untuk passkey | Tidak ditemukan | - |

Masuk daftar Google juga membantu di Bitwarden, karena salinannya disinkronkan lewat [workflow otomatis](https://github.com/bitwarden/android/blob/main/.github/workflows/cron-sync-google-priviledged-browsers.yml). Hari ini salinannya 75 entri, jadi ada jeda.

### Error yang diterima browser tak terdaftar

- Di sisi penyedia: `IllegalStateException` dari `getOrigin()`. Bitwarden mengubahnya menjadi pesan "Passkey operation failed because browser is not privileged". ([strings.xml](https://github.com/bitwarden/android/blob/main/ui/src/main/res/values/strings.xml))
- Di halaman web, menurut pemetaan WebView ([CredManHelper.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/webauthn/android/java/src/org/chromium/components/webauthn/cred_man/CredManHelper.java) dan [authentication_credentials_container.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/third_party/blink/renderer/modules/credentialmanagement/authentication_credentials_container.cc)):

| Hasil dari Credential Manager | Error di JavaScript |
|---|---|
| Dibatalkan pengguna | `NotAllowedError` |
| `TYPE_NO_CREDENTIAL` (saat login) | `NotAllowedError` |
| `TYPE_UNKNOWN`, `TYPE_NO_CREATE_OPTIONS`, `TYPE_INTERRUPTED` | `NotReadableError`: "An unknown error occurred while talking to the credential manager." |

- Error persis yang dikirim **Google Password Manager** ke browser tak terdaftar tidak didokumentasikan. Baris mana yang terjadi harus dilihat di perangkat.

## 5. Kata sandi di browser WebView

### (a) Layanan autofill Android

**WebView sudah melaporkan data yang dibutuhkan.**
- `FormData.fillViewStructure` mengisi `setWebDomain(mHost)` untuk form dan `setWebDomain(field.mOrigin)` untuk tiap kolom, ditambah atribut HTML dan `autocomplete`. Origin iframe jadi terlihat per kolom. [Kode] ([FormData.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/android_autofill/browser/java/src/org/chromium/components/autofill/FormData.java))
- Saat form dikirim, WebView memanggil `AutofillManager.commit()` sendiri. ([AutofillProvider.java](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/android_autofill/browser/java/src/org/chromium/components/autofill/AutofillProvider.java)) Pov tidak perlu memanggilnya.
- `WebView` mengubah `importantForAutofill` dari `AUTO` menjadi `YES`. ([WebView.java](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/webkit/WebView.java)) Pov tidak mengubahnya, jadi **autofill seharusnya sudah aktif hari ini**. [Inferensi, belum diuji di Pov]
- `setSaveFormData` "does not have any effect" sejak Android 8, dan `setSavePassword` usang sejak API 18. ([WebSettings](https://developer.android.com/reference/android/webkit/WebSettings)) Keduanya tidak perlu dipakai.

**Yang menentukan adalah kepercayaan layanan pada domain dari Pov.**
- Android menyarankan layanan memverifikasi hubungan domain dan app. Bila gagal, layanan sebaiknya memperingatkan pengguna. Browser terkenal boleh masuk daftar yang dicek lewat sertifikat. [Dok] ([AutofillService](https://developer.android.com/reference/android/service/autofill/AutofillService))

| Layanan | Perlakuan pada browser tak terdaftar | Sumber |
|---|---|---|
| Bitwarden | URI dibuat dari `webDomain` yang dilaporkan. Simpan bisa ditawarkan bila bukan mode kompatibilitas | [AUTOFILL.md](https://github.com/bitwarden/android/blob/main/docs/AUTOFILL.md), [SaveInfoBuilderImpl.kt](https://github.com/bitwarden/android/blob/main/app/src/main/kotlin/com/x8bit/bitwarden/data/autofill/builder/SaveInfoBuilderImpl.kt) |
| 1Password | Karyawan 1Password (Januari 2024): browser tak didukung seperti Via "will not fill or will not fill as expected, such as treating the browser as an app" | [forum 1Password](https://www.1password.community/1password-at-home-31/autofill-not-working-in-third-party-browsers-on-android-3592) |
| Google | Tidak ditemukan dokumentasinya. Wajib diuji | - |

Mode kompatibilitas ditujukan untuk browser yang tidak mendukung autofill secara native. Pov sebaiknya tidak meminta masuk daftar itu, karena di sana Bitwarden justru tidak menawarkan simpan.

**"Hanya untuk situs tertentu"** diatur oleh layanan, bukan Pov. Pov bisa menambah sakelar umum lewat `importantForAutofill`, seperti [EinkBro](https://github.com/plateaukao/einkbro/blob/main/app/src/main/java/info/plateaukao/einkbro/view/WebViewConfigApplier.kt) dan [woheller69/browser](https://github.com/woheller69/browser).

### (b) Penyimpan bawaan

- `androidx.security:security-crypto` **jangan dipakai**: semua API usang sejak 1.1.0 dan "There won't be any subsequent releases of this library". ([kriptografi Android](https://developer.android.com/privacy-and-security/cryptography), [catatan rilis](https://developer.android.com/jetpack/androidx/releases/security)) Penggantinya adalah API platform dan Android Keystore.
- Keystore: "Key material never enters the application process", dan kunci bisa mewajibkan autentikasi pengguna. ([Android Keystore](https://developer.android.com/privacy-and-security/keystore))
- [Inferensi] Desain paling kecil untuk Pov: SQLite biasa, kolom kata sandi dienkripsi AES-GCM dengan kunci Keystore, `BiometricPrompt` sebelum mengisi atau menampilkan. SQLCipher tidak wajib. Pov sudah memakai `allowBackup="false"`, jadi data terenkripsi tidak ikut tercadangkan tanpa kuncinya.

Risiko dan penangkalnya [Inferensi, kecuali yang bertautan]:

| Risiko | Penangkal |
|---|---|
| Halaman memalsukan domain | Jangan percaya origin yang dikirim skrip. Pakai `sourceOrigin` dan `isMainFrame` dari [`addWebMessageListener`](https://developer.android.com/reference/androidx/webkit/WebViewCompat), bukan `addJavascriptInterface` |
| Halaman mengirim data palsu ke bridge | Jalankan skrip di world terisolasi bila `JS_INJECTION_IN_FRAME_AND_WORLD` tersedia. Batasi ukuran pesan |
| XSS membaca kolom yang sudah terisi | Isi hanya setelah pengguna memilih akun. Jangan isi saat halaman dimuat. XSS setelah pengisian tidak bisa dicegah browser |
| Iframe lintas origin | Versi pertama: hanya frame utama |
| Form mengirim ke origin lain | Peringatkan bila `action` beda situs |
| Subdomain jahat | Cocokkan origin persis. Pencocokan eTLD+1 lebih nyaman tetapi membagi kata sandi antar subdomain. Pov sudah punya Public Suffix List |
| HTTP | Hanya HTTPS |
| Clipboard | Hindari salin. Bila ada, tandai [`EXTRA_IS_SENSITIVE`](https://developer.android.com/develop/ui/views/touch-and-input/copy-paste) |
| Penyamaran | Jangan simpan atau tawarkan simpan di tab incognito |
| Dua dialog simpan sekaligus | Batalkan autofill sistem saat Pov menangani, seperti [DuckDuckGo](https://github.com/duckduckgo/Android/blob/develop/autofill/autofill-impl/src/main/java/com/duckduckgo/autofill/impl/systemautofill/SystemAutofillServiceSuppressor.kt) |

### (c) Credential Manager dengan `PasswordCredential`

- Origin bisa diisi: konstruktor `CreatePasswordRequest(..., origin, ...)` dan `GetCredentialRequest.Builder.setOrigin()`. Di API 34+ tanpa izin `CREDENTIAL_MANAGER_SET_ORIGIN` hasilnya `SecurityException`. [Dok] ([CreatePasswordRequest](https://developer.android.com/reference/androidx/credentials/CreatePasswordRequest), [GetCredentialRequest.Builder](https://developer.android.com/reference/androidx/credentials/GetCredentialRequest.Builder))
- Hambatannya sama dengan passkey: penyedia harus mempercayai Pov.
- **Jangan panggil tanpa origin.** Kredensial akan terikat ke app Pov, bukan ke situs. Chromium sendiri memblokirnya: "In app mode, Credential Manager returns passwords saved for the embedding app rather than for the calling origin, so they must not be exposed to arbitrary web content." (Fido2CredentialRequest.java)

## 6. Browser WebView lain

| Browser | Kata sandi | Passkey |
|---|---|---|
| DuckDuckGo | Penyimpan sendiri | Ya, `FOR_BROWSER` |
| [Lightning](https://github.com/anthonycr/Lightning-Browser/blob/main/app/src/main/java/acr/browser/lightning/browser/tab/WebViewFactory.kt) | Autofill Android (`IMPORTANT_FOR_AUTOFILL_YES`) | Tidak ditemukan di kode |
| [EinkBro](https://github.com/plateaukao/einkbro/blob/main/app/src/main/java/info/plateaukao/einkbro/view/WebViewConfigApplier.kt) | Autofill Android, bisa dimatikan | Tidak ditemukan di kode |
| [woheller69/browser](https://github.com/woheller69/browser) (turunan FOSS Browser) | Autofill Android, default mati | Tidak ditemukan di kode |
| Via | Closed source, tidak diperiksa | Tidak diperiksa |

### DuckDuckGo: kata sandi

- Skrip di halaman mendeteksi form dan memanggil bridge native `BrowserAutofill` (`getAutofillData`, `storeFormData`). URL diambil dari WebView, bukan dari skrip. ([AutofillJavascriptInterface.kt](https://github.com/duckduckgo/Android/blob/develop/autofill/autofill-impl/src/main/java/com/duckduckgo/autofill/impl/AutofillJavascriptInterface.kt))
- Penyimpanan dua lapis: database Room yang dienkripsi SQLCipher, lalu kata sandi dienkripsi lagi dengan kunci kedua. Kuncinya disimpan di preferences terenkripsi. ([SecureStorageDatabaseFactory.kt](https://github.com/duckduckgo/Android/blob/develop/autofill/autofill-impl/src/main/java/com/duckduckgo/autofill/impl/securestorage/SecureStorageDatabaseFactory.kt), [L2DataTransformer.kt](https://github.com/duckduckgo/Android/blob/develop/autofill/autofill-impl/src/main/java/com/duckduckgo/autofill/impl/securestorage/L2DataTransformer.kt), [SecureStorageKeyStore.kt](https://github.com/duckduckgo/Android/blob/develop/autofill/autofill-impl/src/main/java/com/duckduckgo/autofill/store/keys/SecureStorageKeyStore.kt))
- Autentikasi perangkat (biometrik atau PIN) wajib di produksi, dengan masa tenggang. ([DeviceAuthenticator.kt](https://github.com/duckduckgo/Android/blob/develop/autofill/autofill-impl/src/main/java/com/duckduckgo/autofill/impl/deviceauth/DeviceAuthenticator.kt))
- "Jangan simpan" adalah tabel `never_saved_sites` berisi eTLD+1. ([NeverSavedSiteRepository.kt](https://github.com/duckduckgo/Android/blob/develop/autofill/autofill-impl/src/main/java/com/duckduckgo/autofill/impl/store/NeverSavedSiteRepository.kt))

### DuckDuckGo: passkey

- Kode pengaktifannya hampir sama dengan commit `d7a64b7`: cek fitur, lalu `setWebAuthenticationSupport(..., FOR_BROWSER)`. Bedanya, hanya aktif di build yang terdaftar. ([WebViewPasskeyInitializer.kt](https://github.com/duckduckgo/Android/blob/develop/app/src/main/java/com/duckduckgo/app/browser/webauthn/WebViewPasskeyInitializer.kt))
- Konfigurasi jarak jauh mereka menyalakan `passkeySupport` untuk 100% pengguna mulai versi 5.297.0 (`52970000`). ([autofill.jsonc](https://github.com/duckduckgo/privacy-configuration/blob/main/overrides/android/autofill.jsonc)) Ini bukti terkuat bahwa jalur `FOR_BROWSER` + daftar Google layak dipakai browser WebView.

## Implikasi untuk Pov (opsi, bukan keputusan)

### Passkey

- **A. Daftar ke Google dulu, aktifkan setelah disetujui.** Kode sangat sedikit. Pengguna tidak pernah melihat passkey yang gagal. Kekurangan: menunggu keputusan yang tidak pasti, dan butuh halaman Privacy Policy serta Terms.
- **B. Aktifkan sekarang sebagai opsi eksperimen, default mati.** Pengguna Bitwarden di Android 14+ bisa memakainya. Kekurangan: bagi pengguna GPM, situs akan menawarkan passkey yang gagal. Perlu penjelasan di pengaturan.
- **C. Aktifkan untuk semua sekarang.** Tidak disarankan: alasan sama dengan B, tetapi menimpa semua pengguna.
- Apa pun pilihannya: jangan memalsukan dukungan conditional UI, dan simpan kunci rilis baik-baik.

### Kata sandi

- **A. Andalkan autofill Android.** Uji dulu di Pov apa adanya, lalu tambah sakelar dan pintasan ke pengaturan autofill sistem bila perlu. Tidak ada kata sandi yang disimpan Pov. Kekurangan: hasil berbeda per layanan, dan daftar situs diatur di layanan itu.
- **B. Penyimpan bawaan.** Kendali penuh: Simpan, Perbarui, Jangan pernah untuk situs ini, dan daftar situs. Kekurangan: deteksi form, enkripsi, layar pengelola, impor/ekspor, dan tanggung jawab keamanan. Form bertahap (username dulu, kata sandi di halaman berikutnya) perlu penanganan khusus.
- **C. Credential Manager dengan origin.** Baru masuk akal setelah masuk daftar Google.

**Rekomendasi [Inferensi]:** kirim formulir Google dan uji autofill Android sekarang, karena keduanya murah. Bangun penyimpan bawaan hanya bila uji itu menunjukkan layanan Google tidak menawarkan simpan atau isi di Pov, atau bila daftar per situs di dalam Pov memang wajib.

## Belum terverifikasi

Perlu diuji di ponsel:
- Apakah autofill Google mengisi dan menawarkan simpan di Pov dengan domain situs yang benar.
- Error persis dari GPM untuk Pov yang belum terdaftar.
- Alur daftar tepercaya Bitwarden dengan Pov, dan apakah passkey berhasil dibuat serta dipakai.
- Perilaku `FOR_BROWSER` di Android 8 sampai 13.
- Apakah `androidx.credentials` memang tidak dibutuhkan di Android 14+.
- Apa yang terjadi bila `FOR_BROWSER` dipakai tanpa izin `CREDENTIAL_MANAGER_SET_ORIGIN`.

Tidak ditemukan di sumber primer:
- Kriteria Google untuk menerima atau menolak browser, dan apakah distribusi lewat GitHub saja cukup.
- Aturan kepercayaan domain di layanan autofill Google.
- Aturan passkey 1Password untuk browser tak terdaftar, dan daftar app Samsung Pass.
- Versi WebView minimum resmi.
- Cara kerja Via (closed source).

## Batas riset

- Pernyataan 1Password berasal dari karyawan di forum resmi, bertanggal Januari 2024. Bisa sudah berubah.
- "Tidak ditemukan di kode" berarti pencarian kode GitHub tidak memberi hasil, bukan bukti pasti.
- Status `passkeySupport` DuckDuckGo dibaca dari repo konfigurasi, bukan dari app yang berjalan.

## Hasil uji di HP (2026-12-27, Android 14, WebView 159, build debug)

- **Simpan kata sandi lewat Google: jalan.** Setelah login di halaman tes, muncul "Save password to Google Password Manager?". Mengisi kata sandi yang sudah tersimpan belum diuji.
- **Passkey lewat Google: ditolak.** Log Google Play services: `rejecting asserted origin from app ...` lalu `Origin is not being returned as the calling app did notmatch the privileged allowlist`. Halaman menerima "An unknown error occurred while talking to the credential manager".
- **Passkey lewat KeePassDX:** dialog "Create passkey for webauthn.io?" muncul. Pembuatan sampai selesai belum diuji.
- **Isi kata sandi lewat KeePassDX:** saran muncul di login GitHub. Tawaran simpan mati secara bawaan di KeePassDX ("Ask to save data").
