# Branching dan stabilitas `main`

`main` adalah branch rilis. `main` WAJIB selalu stabil: bisa di-build, lolos test, dan siap dipakai user. Aturan ini berlaku untuk semua agent dan kontributor.

## Aturan wajib

1. **Jangan ngoding di `main`.** Semua perubahan kode, fix, refactor, dokumentasi fitur, dan eksperimen dikerjakan di branch kerja lokal terpisah yang dibuat dari `main` terbaru (contoh: `feat/nama-fitur`, `fix/nama-bug`, `docs/nama-doc`).
2. **Jangan commit langsung ke `main`.** Commit dulu ke branch kerja lokal.
3. **Branch kerja hanya lokal.** JANGAN push branch kerja ke GitHub. GitHub hanya berisi branch `main`.
4. **Fitur belum stabil JANGAN di-merge ke `main`.** Kalau fitur masih eksperimen, belum dites, atau masih ada bug, tetap di branch kerja. Jangan merge setengah jadi.
5. **Merge ke `main` hanya setelah stabil dan terverifikasi.** Minimal:
   - test Rust lulus (`cargo fmt -- --check`, `cargo clippy --all-targets -- -D warnings`, `cargo test`),
   - build APK release lulus dan `libpov_core.so` ada di APK,
   - perilaku baru sudah dicek manual/otomatis, termasuk edge case yang diminta.
6. **Amankan kontribusi orang lain.** Sebelum merge/push ke `main`: `git fetch origin`, gabungkan `origin/main` terbaru ke branch kerja (rebase atau merge). Jangan menimpa atau force-push commit kontributor.
7. **Jangan tinggal di `main` setelah selesai.** Setelah commit di branch kerja atau setelah merge ke `main`, checkout kembali ke branch kerja lama (`git checkout <branch-kerja>`). Repo tidak boleh ditinggal di `main`.

## Alur kerja standar

```bash
git fetch origin
git checkout -b feat/nama-fitur main
# ngoding + verifikasi
git add <file-perubahan>
git commit -m "feat: short imperative summary"
# branch tetap lokal, JANGAN git push branch ini
```

Kalau fitur sudah stabil dan siap masuk `main`:

```bash
git fetch origin
git rebase origin/main
git checkout main
git pull --ff-only origin main
git merge --no-ff feat/nama-fitur
# jalankan verifikasi terakhir di main
git push origin main
git checkout feat/nama-fitur
```

Yang di-push ke GitHub hanya `main`.

## Fitur rusak

Kalau fitur di `main` ternyata rusak atau tidak stabil: revert commit-nya (atau buat fix di branch kerja lokal lalu merge setelah terverifikasi). Jangan biarkan `main` dalam keadaan rusak.
