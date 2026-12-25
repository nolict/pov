# Ekstensi Pov

Engine ekstensi ada di APK; ekstensi sendiri adalah paket data `.povx` yang diunduh dari
store GitHub [`nolict/pov-extension`](https://github.com/nolict/pov-extension). Ekstensi baru
dan update ekstensi tidak memerlukan update APK, selama memakai API engine yang sudah ada.

## Store

- URL katalog: `https://raw.githubusercontent.com/nolict/pov-extension/main/store.json`
- Format `store.json`:

```json
{
  "version": 1,
  "extensions": [
    {
      "id": "obsidian-web-clipper",
      "name": "Obsidian Web Clipper",
      "version": "1.8.5",
      "description": "Save and highlight web pages in Obsidian.",
      "author": "Obsidian",
      "package": "packages/obsidian-web-clipper-1.8.5.povx",
      "sha256": "<sha256 file povx>",
      "minEngineVersion": 1,
      "premium": false
    }
  ]
}
```

- `package` di-resolve relatif terhadap URL `store.json`.
- `sha256` diverifikasi sebelum ekstrak; paket yang tidak cocok ditolak.
- `minEngineVersion` menyaring paket yang membutuhkan engine lebih baru dari APK.
- `premium` dicadangkan untuk monetisasi; engine sekarang menginstal semua paket.
- Aplikasi memuat katalog dan mengecek update saat start (scope IO) dan tombol **Refresh**
  di panel Extensions. Versi lebih tinggi otomatis diunduh dan dipasang.

## Format `.povx`

`.povx` adalah arsip ZIP biasa berisi `manifest.json` + seluruh file ekstensi.

```json
{
  "engineVersion": 1,
  "id": "obsidian-web-clipper",
  "name": "Obsidian Web Clipper",
  "version": "1.8.5",
  "description": "...",
  "author": "Obsidian",
  "defaultLocale": "en",
  "permissions": ["storage", "activeTab", "scripting", "tabs", "sidePanel"],
  "background": "background.js",
  "backgroundType": "classic",
  "popup": "popup.html",
  "options": "settings.html",
  "sidePanel": "side-panel.html",
  "contentScripts": [
    {
      "matches": ["http://*/*", "https://*/*"],
      "excludeMatches": [],
      "js": ["content-loader.js"],
      "css": [],
      "runAt": "document_end"
    }
  ]
}
```

- `id`: `[a-z0-9._-]`, 2-64 karakter.
- `backgroundType`: `classic` untuk script IIFE/webpack, `module` untuk ES module yang punya
  `import`/`export`. Background berjalan di WebView tersembunyi dan mulai saat app start.
- `popup` / `options` / `sidePanel` berisi path relatif; dijalankan di WebView dialog.
- `contentScripts` disuntik ke halaman yang cocok. Content script tambahan bisa disuntik
  runtime oleh background lewat `chrome.scripting.executeScript({files:[...]})`.

## Resep konversi ekstensi Chrome ke `.povx`

Contoh: Obsidian Web Clipper `1.8.5` (`cnjifjpddelmedmihgijeibhnjfabmlf`).

1. Unduh dan unpack CRX dari Chrome Web Store:

```bash
curl -sSL "https://clients2.google.com/service/update2/crx?response=redirect&prodversion=140.0.0.0&acceptformat=crx3&x=id%3Dcnjifjpddelmedmihgijeibhnjfabmlf%26uc" -o ext.crx
```

   CRX3: 4 byte magic `Cr24`, 4 byte versi, 4 byte panjang header; buang `12 + panjang`
   byte pertama, sisanya ZIP biasa. Ekstrak ZIP ke folder kerja.

2. Tulis `manifest.json` format Pov:

| Chrome | Pov |
|---|---|
| `action.default_popup` | `popup` |
| `side_panel.default_path` | `sidePanel` |
| `options_ui.page` / `options_page` | `options` |
| `background.service_worker` | `background` + `backgroundType: "module"` (MV3) atau `"classic"` bila hasil bundle IIFE |
| `background.scripts` | `background` (satu script) + `"classic"` |
| `content_scripts[]` | `contentScripts[]` (`matches`, `excludeMatches`, `js`, `css`, `runAt`) |
| `default_locale` | `defaultLocale` (file `_locales/<locale>/messages.json` dibaca engine) |
| `permissions` | `permissions` (hanya informasi; yang dipakai adalah shim API engine) |

3. Tidak perlu mengubah kode ekstensi. Engine menyediakan `chrome.*`/`browser.*` shim:
   - `runtime` (`id`, `getURL`, `sendMessage`, `onMessage`, `connect`, `onInstalled`)
   - `storage` (`local`, `sync`, `session`, `onChanged`)
   - `i18n` (`getMessage`, `getUILanguage`)
   - `tabs` (`query`, `get`, `create`, `update`, `sendMessage` ke content script)
   - `scripting` (`executeScript` files/func, `insertCSS`, `removeCSS`)
   - `contextMenus`, `alarms`, `action`, `sidePanel`, `windows`, `commands`,
     `declarativeNetRequest` (rules disimpan di memori; tidak mengubah header jaringan)

   Batas: JS berjalan di world halaman (bukan isolated world), `captureVisibleTab` ditolak,
   alarm tidak persisten setelah app ditutup, DNR tidak memodifikasi request nyata.

4. Catatan khusus Obsidian Web Clipper:
   - `backgroundType: "classic"` (background.js adalah bundle webpack IIFE).
   - `contentScripts` cukup `content-loader.js`; `content.js` (2,7 MB) disuntik oleh
     background lewat `chrome.scripting.executeScript({files:["content.js"]})`.
   - Popup memakai `browser-polyfill`, `runtime.sendMessage` ke background, dan
     `navigator.clipboard`; semuanya didukung.
   - `_locales` disalin apa adanya.

5. Pack menjadi `.povx` (ZIP; boleh `zip -r` biasa) dan hitung sha256:

```bash
cd obsidian-web-clipper && zip -qr ../obsidian-web-clipper-1.8.5.povx .
sha256sum obsidian-web-clipper-1.8.5.povx
```

6. Publikasi ke repo store:
   - taruh paket di `packages/<id>-<version>.povx`
   - tambah/ubah entri di `store.json` (termasuk `sha256` baru)
   - commit dan push; aplikasi akan mengambil update pada refresh berikutnya.

## Kode engine di APK

| File | Tanggung jawab |
|---|---|
| `extensions/ExtensionFormat.kt` | Parser `manifest.json`, validasi path, unzip `.povx`, match pattern, sha256 |
| `extensions/ExtensionManager.kt` | State terpasang, fetch store, install/update, background host, storage, i18n, context menu, runtime messaging, scripting |
| `extensions/ExtensionScripts.kt` | Shim JS `chrome.*` untuk halaman, popup, dan background |
| `extensions/ExtensionRuntime.kt` | Bridge JNI/JS + server aset `https://pov-extension.invalid/<id>/` |
| `ExtensionPanels.kt` | Panel store/terpasang + dialog popup/options/side panel |
