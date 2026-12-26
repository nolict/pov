# 0002. Ekstensi native dengan API sendiri

- Status: accepted
- Date: 2026-12-26

## Context
Pengguna ingin menambah kemampuan Pov sendiri dan membagikannya lewat GitHub. Android System WebView tidak punya API ekstensi. Dua percobaan sebelumnya dihapus: tiruan API Chrome (`da23a47`) dan paket `.povx` dari satu store (`ff7f303`). Keduanya meniru `chrome.*` dan menjalankan script di world halaman, sehingga situs bisa mengganggunya.

## Options considered
1. Tiruan `chrome.*` - pros: ekstensi yang ada bisa dipakai; cons: permukaan API sangat besar, selalu tertinggal, sudah dua kali gagal.
2. Userscript - pros: kecil; cons: tidak ada panel, tema, atau tombol menu.
3. Format dan API sendiri, mirip plugin Obsidian - pros: kecil dan dikendalikan penuh; cons: ekstensi harus ditulis khusus untuk Pov.
4. Kode DEX yang dimuat aplikasi - pros: bebas mengubah UI; cons: tanpa sandbox, kode dari GitHub mendapat cookie, riwayat, dan file.

## Decision
Opsi 3. Sumbernya rilis GitHub terbaru dari repositori publik mana pun. Isolated world wajib. UI hanya berubah lewat titik yang disediakan: menu, panel, dan warna. Opsi 4 ditunda, bukan ditutup; ia butuh ADR sendiri tentang kepercayaan.

## Consequences
- Pov tidak memeriksa kode orang lain, jadi layar persetujuan harus jujur: ekstensi yang boleh membaca sebuah situs juga bisa mengirim isinya keluar. Izin membatasi `pov.*`, bukan isi halaman.
- Update tidak pernah terpasang sendiri, supaya akun GitHub yang dibajak tidak langsung menjalankan kode di ponsel pengguna.
- API yang sudah dirilis harus tetap berjalan; perubahan yang merusak menaikkan `API_VERSION`.
