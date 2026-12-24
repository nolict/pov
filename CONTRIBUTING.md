# Kontribusi

Terima kasih sudah mau ikut mengembangkan Pov. Perubahan besar sebaiknya dibuka sebagai issue dulu supaya arahnya jelas sebelum menulis kode.

## Alur

1. Fork repo, lalu buat branch dari `main`.
2. Kerjakan perubahan dan tambahkan test bila menyentuh logika murni.
3. Pastikan test Rust lulus:

   ```bash
   cd core
   cargo fmt -- --check
   cargo clippy --all-targets -- -D warnings
   cargo test
   ```

4. Pastikan build APK release lulus (langkah lengkap di [README.md](README.md), bagian Build sendiri):

   ```bash
   ./gradlew :app:assembleRelease
   ```

5. Commit dengan Conventional Commits: bahasa Inggris, satu baris, tanpa scope, tanpa titik di akhir, maksimal 72 karakter, tanpa body. Contoh: `fix: keep video playing when the tab is pinned`.
6. Push branch dan buka pull request ke `main`. Jelaskan apa yang berubah dan kenapa.

## Aturan

- Jangan commit artefak build: `app/src/main/jniLibs/`, `app/build/`, `core/target/`, `dist/`, `local.properties`.
- Jangan tambah dependency tanpa kebutuhan nyata.
- Jaga default keamanan WebView: akses file/content mati, mixed content diblokir, hanya http/https.
- Nama simbol JNI harus tetap cocok: `Java_com_pov_browser_core_PovCore_resolveAddress`.
- Jangan menimpa commit orang lain atau force-push ke `main`.

Dengan mengirim kontribusi, kamu setuju karyamu dirilis di bawah GPLv3 yang sama dengan repo ini.
