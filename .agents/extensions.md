# Membuat ekstensi Pov

Contoh lengkap: `pov-screenshot`.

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
  "permissions": ["menu", "panel", "storage", "background", "theme", "capture"],
  "content": { "js": "main.js", "css": "styles.css" },
  "panel": "panel.html",
  "background": { "js": "background.js", "pageLoaded": true },
  "menu": [{ "id": "go", "title": "Go", "places": ["page", "link", "image"], "panel": false }],
  "theme": { "dark": { "primary": "#ffb000", "background": "#102030", "surface": "#1c3148", "text": "#f0f4f8" } }
}
```

- Wajib: `apiVersion`, `id` (a-z, 0-9, `-`), `name`, `version` (angka dan titik).
- `icon`: opsional, PNG persegi dengan latar transparan atau penuh, sebaiknya 192 x 192. Tampil dengan warnanya sendiri di menu, panel Ekstensi, dan dialog persetujuan. Tanpa ini Pov memakai ikon puzzle.
- `matches`: `skema://host/path`. `*://*/*` berarti semua situs; `*.example.com` termasuk `example.com`.
- `permissions`: tulis hanya yang dipakai. Yang tidak ditulis ditolak. Izin baru dalam update meminta persetujuan lagi.
- `menu`: tanpa `places` tombol muncul di menu utama; `link` dan `image` untuk menu tekan-lama. `"panel": true` langsung membuka panel.
- `theme`: `light`, `dark`, atau keduanya. Kontras `text` minimal 4,5 terhadap `background` dan `surface`.

## Tempat kode berjalan

| Bagian | Berjalan | Jaringan |
|---|---|---|
| `content` | Di halaman yang cocok, setelah DOM siap, terpisah dari script halaman | Seperti halaman |
| `panel` | Selama panel terbuka. Tulis script dan CSS di dalam HTML-nya | Tidak ada |
| `background` | Dibangunkan oleh kejadian, berhenti setelah 30 detik menganggur. Simpan data di `pov.storage` | Tidak ada |

## API `pov`
Semua fungsi mengembalikan Promise, kecuali pendaftar `on...`.

| Fungsi | Izin | Keterangan |
|---|---|---|
| `pov.menu.onClick(fn)` | `menu` | `{ id, url, linkUrl?, imageUrl? }`, dikirim ke `content` di tab aktif dan ke `background` |
| `pov.panel.open()`, `close()` | `panel` | |
| `pov.theme.set({ light, dark })`, `reset()` | `theme` | Bertahan sampai diganti, dimatikan, atau dihapus |
| `pov.storage.get(key)`, `set(key, value)`, `remove(key)`, `keys()` | `storage` | JSON, total 1 MB per profil |
| `pov.capture.screen()`, `page()`, `area({ x, y, width, height })` | `capture` | Hanya dari `content`. Piksel CSS dari sudut kiri atas halaman. Hasilnya `{ width, height, truncated }`; gambarnya hanya untuk pengguna |
| `pov.timer.set(name, seconds, repeat)`, `clear(name)`, `onFire(fn)` | `background` | 30 detik sampai 7 hari, maksimal 10. Hanya selama Pov hidup; yang terlewat berjalan saat Pov dibuka |
| `pov.page.onLoaded(fn)` | | `{ url, title, active }`, hanya di `background` dengan `"pageLoaded": true` |
| `pov.message.send(data)`, `onReceive(fn)` | | Ke bagian lain dari ekstensi yang sama. Jawaban pertama yang tidak `undefined` dikembalikan |
| `pov.id`, `pov.version`, `pov.apiVersion`, `pov.script` | | |
