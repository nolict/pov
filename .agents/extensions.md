# Membuat ekstensi Pov

Contoh: `pov-screenshot` (kecil), `pov-obsidian-clipper` (ekstensi browser yang di-port, dengan halaman pengaturan), `pov-authenticator-2fa` (port dengan WebAssembly dan `pov.session`).

## Rilis
Buat repositori GitHub publik dan sebuah rilis. Unggah file berikut sebagai aset rilis, bukan hanya di dalam repositori. Pov membaca rilis terbaru yang bukan pre-release. Setiap file maksimal 2 MB, tanpa folder.

```bash
gh release create 1.0.0 manifest.json main.js icon.png
```

Naikkan `version` di manifest pada setiap rilis; dari situ Pov tahu ada versi baru (dicek sekali sehari, dipasang oleh pengguna).

## manifest.json

```json
{
  "apiVersion": 1,
  "id": "my-extension",
  "name": "My extension",
  "version": "1.0.0",
  "description": "What it does.",
  "icon": "icon.png",
  "matches": ["https://*.example.com/*"],
  "permissions": ["menu", "panel", "storage", "background", "theme", "capture", "tabs", "network", "clipboard"],
  "content": { "js": "main.js", "css": "styles.css" },
  "panel": "panel.html",
  "settings": "settings.html",
  "files": ["panel.js", "panel.css", "more.html"],
  "background": { "js": "background.js", "pageLoaded": true },
  "menu": [{ "id": "go", "title": "Go", "places": ["page", "link", "image"], "panel": false }],
  "theme": { "dark": { "primary": "#ffb000", "background": "#102030", "surface": "#1c3148", "text": "#f0f4f8" } }
}
```

- Wajib: `apiVersion`, `id` (a-z, 0-9, `-`), `name`, `version` (angka dan titik).
- `icon`: opsional, PNG persegi dengan latar transparan atau penuh, sebaiknya 192 x 192. Tampil dengan warnanya sendiri di menu, panel Ekstensi, dan dialog persetujuan. Tanpa ini Pov memakai ikon puzzle.
- `matches`: `skema://host/path`. `*://*/*` berarti semua situs; `*.example.com` termasuk `example.com`.
- `permissions`: tulis hanya yang dipakai. Yang tidak ditulis ditolak. Izin baru dalam update meminta persetujuan lagi.
- `settings`: halaman HTML yang dibuka dari tombol Pengaturan di panel Ekstensi.
- `files`: file tambahan (`.js`, `.css`, `.html`, `.svg`, `.png`), maksimal 20. Panel dan halaman lain memuatnya dengan nama file biasa, misalnya `<script src="panel.js">`. WebAssembly boleh, tetapi filenya harus ditanam di dalam `.js`.
- `menu`: tanpa `places` tombol muncul di menu utama; `link` dan `image` untuk menu tekan-lama. `"panel": true` langsung membuka panel.
- `theme`: `light`, `dark`, atau keduanya. Kontras `text` minimal 4,5 terhadap `background` dan `surface`.

## Tempat kode berjalan

| Bagian | Berjalan | Jaringan |
|---|---|---|
| `content` | Di halaman yang cocok, setelah DOM siap, terpisah dari script halaman | Seperti halaman |
| `panel`, `settings`, dan `.html` lain | Selama terbuka | Tidak ada; dengan izin `network`: gambar, media, font, dan frame https, serta `pov.network.fetch` |
| `background` | Dibangunkan oleh kejadian, berhenti setelah 30 detik menganggur. Simpan data di `pov.storage` | Tidak ada; dengan izin `network`: `pov.network.fetch` |

## API `pov`
Semua fungsi mengembalikan Promise, kecuali pendaftar `on...`.

| Fungsi | Izin | Keterangan |
|---|---|---|
| `pov.menu.onClick(fn)` | `menu` | `{ id, url, linkUrl?, imageUrl? }`, dikirim ke `content` di tab aktif dan ke `background` |
| `pov.panel.open(page?)`, `close()` | `panel` | `page`: file `.html` milik ekstensi, boleh dengan `?query`. Tanpa isi: `panel` dari manifest |
| `pov.theme.set({ light, dark })`, `reset()` | `theme` | Bertahan sampai diganti, dimatikan, atau dihapus |
| `pov.storage.get(key)`, `set(key, value)`, `remove(key)`, `keys()` | `storage` | JSON, total 5 MB per profil |
| `pov.session.get(key)`, `set`, `remove`, `keys` | `storage` | Sama, tetapi hanya di memori dan hilang saat Pov ditutup atau ekstensi dimatikan. Untuk rahasia seperti kunci yang sedang terbuka. Total 1 MB |
| `pov.storage.onChange(fn)` | | `{ key, session }`, di semua bagian yang sedang hidup, termasuk yang mengubahnya |
| `pov.capture.read()` | `capture` | Hanya dari `content`. Bagian halaman yang terlihat sebagai `data:image/jpeg`, untuk ekstensi itu sendiri (misalnya membaca kode QR) |
| `pov.capture.screen()`, `page()`, `area({ x, y, width, height })` | `capture` | Hanya dari `content`. Piksel CSS dari sudut kiri atas halaman. Hasilnya `{ width, height, truncated }`; gambarnya hanya untuk pengguna |
| `pov.timer.set(name, seconds, repeat)`, `clear(name)`, `onFire(fn)` | `background` | 30 detik sampai 7 hari, maksimal 10. Hanya selama Pov hidup; yang terlewat berjalan saat Pov dibuka |
| `pov.page.onLoaded(fn)` | | `{ url, title, active }`, hanya di `background` dengan `"pageLoaded": true` |
| `pov.files.run(name)`, `read(name)` | | `run` menjalankan `.js` dari `files` di dunia script halaman (hanya dari `content`), supaya kode besar baru dimuat saat dibutuhkan. `read` mengembalikan teksnya |
| `pov.tabs.active()`, `get(tabId)` | `tabs` | `{ id, url, title }` atau `null` |
| `pov.tabs.open(url, { here })` | `tabs` | Tab baru, atau tab aktif dengan `here`. Tautan aplikasi lain (`obsidian://`) mengikuti daftar izin Pov: aplikasi yang belum diizinkan ditanyakan dulu |
| `pov.network.fetch(url, { method, headers, body })` | `network` | `{ ok, status, url, type, text }`. Teks saja, tanpa cookie, maksimal 4 MB. `http` ditolak di build release |
| `pov.clipboard.write(text)` | `clipboard` | Android menolak teks sekitar 1 MB ke atas |
| `pov.download.save({ name, text, type })` atau `{ name, base64, type }` | | Pengguna mengonfirmasi setiap file |
| `pov.message.send(data, { tabId })`, `onReceive(fn)` | | `fn(data, from)`, `from` berisi `{ script, tab }`. Tanpa `tabId`: tab aktif. Pesan maksimal 8 juta karakter. Ke bagian lain dari ekstensi yang sama. Jawaban pertama yang tidak `undefined` dikembalikan |
| `pov.id`, `pov.version`, `pov.apiVersion`, `pov.script` | | |
