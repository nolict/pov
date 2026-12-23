# Riset: cara kerja unduhan ADM (com.dv.adm)

Tanggal akses sumber: 2026-12-23. ADM closed source. APK tidak diunduh atau dibongkar.

Label yang dipakai:
- **[Dev]**: pernyataan pengembang.
- **[Std]**: perilaku protokol standar.
- **[Inferensi]**: kesimpulan kami, bukan fakta ADM.

Keyakinan:
- **Tinggi**: halaman resmi dibaca langsung.
- **Sedang**: tulisan pengembang di 4PDA yang hanya terbaca lewat ringkasan indeks pencarian (halaman aslinya menjawab HTTP 403), atau kanal yang status resminya hanya klaim sendiri.

## Jawaban singkat

- ADM menyatakan sampai **16 bagian per file** dan **5 file bersamaan** ([Google Play](https://play.google.com/store/apps/details?id=com.dv.adm&hl=en)). Situs pengembang masih menulis 9 bagian dan 3 file ([advancedapp.kz](https://advancedapp.kz)). Changelog 4PDA menyebut kenaikan ke 5 dan 16 terjadi di versi 10.4, jadi angka di situs tampaknya usang.
- ADM menyatakan mendukung pause, resume, dan lanjut otomatis setelah error atau koneksi putus. Cara pembagian file, validasi saat resume, dan format file sementara **tidak didokumentasikan** untuk versi sekarang.
- [Inferensi] "Bagian" ADM hampir pasti berupa beberapa request HTTP `Range`, karena itu mekanisme standar untuk mengambil potongan file. ADM tidak menyatakannya di sumber yang terbaca.
- Untuk rancangan Pov, acuan yang bisa diverifikasi adalah kode Chromium dan aria2. Chromium memakai 3 request per file dengan potongan minimum sekitar 1,3 MiB. aria2 membagi ulang celah terbesar secara dinamis.
- Batas terbesar justru dari Android: foreground service `dataSync` dibatasi 6 jam per 24 jam (target API 35+) dan tidak boleh dimulai dari `BOOT_COMPLETED`. Alternatif resminya adalah user-initiated data transfer job (API 34+).

## Fakta ADM

Versi di Play saat diakses: 14.0.44.

| Topik | Pernyataan pengembang | Sumber | Keyakinan |
|---|---|---|---|
| Bagian per file | "multithreading (16 parts)" | [Play](https://play.google.com/store/apps/details?id=com.dv.adm&hl=en) | Tinggi |
| File bersamaan | "up to five files simultaneously", sisanya antre | [Play](https://play.google.com/store/apps/details?id=com.dv.adm&hl=en) | Tinggi |
| Angka lama | 9 bagian, 3 file | [advancedapp.kz](https://advancedapp.kz) | Tinggi (isi halaman), tetapi usang |
| Jumlah bagian per unduhan | Bisa diatur per unduhan bersama User-Agent dan Referer (v1.7.7) | [4PDA](https://4pda.to/forum/index.php?showtopic=280941) | Sedang, versi lama |
| Ukuran bagian minimum | Ada pengaturan timeout dan ukuran section minimum (v1.4.4, saat itu maksimal 8 section). Nilainya tidak ditemukan | [4PDA](https://4pda.to/forum/index.php?showtopic=280941) | Sedang, versi lama |
| Resume | "resume after failure", "autoresume after errors and break of connection" | [Play](https://play.google.com/store/apps/details?id=com.dv.adm&hl=en) | Tinggi |
| Resume setelah app dimulai ulang | Melanjutkan setelah koneksi putus atau program dimulai ulang | [4PDA](https://4pda.to/forum/index.php?showtopic=280941) | Sedang |
| State | Daftar unduhan disimpan ke file otomatis tiap 5 detik untuk pemulihan setelah crash (v0.7.4) | [4PDA](https://4pda.to/forum/index.php?showtopic=280941) | Sedang, versi sangat lama |
| Retry | Batas jumlah error per unduhan dan jeda setelah error (v1.6.3); menunggu koneksi kembali (v2.5.5). Nilai default tidak ditemukan | [4PDA](https://4pda.to/forum/index.php?showtopic=280941) | Sedang, versi lama |
| Tanpa dukungan resume | Menampilkan pesan bahwa file tidak bisa di-resume atau diunduh multithread (v1.6.1). Perilaku fallback tidak dijelaskan | [4PDA](https://4pda.to/forum/index.php?showtopic=280941) | Sedang, versi lama |
| Alokasi file | Opsi "create an empty file to accelerate downloading" | [Play](https://play.google.com/store/apps/details?id=com.dv.adm&hl=en) | Tinggi |
| Detail alokasi | File kosong berukuran penuh dibuat saat multithread, hanya untuk file di atas 10 MB (v1.5.9) | [4PDA](https://4pda.to/forum/index.php?showtopic=280941) | Sedang, versi lama |
| Batas kecepatan | "changing the maximum speed in real time" | [Play](https://play.google.com/store/apps/details?id=com.dv.adm&hl=en) | Tinggi |
| Penyimpanan | Folder bisa dipilih, folder per tipe file, kartu SD "for Lollipop and Marshmallow" | [Play](https://play.google.com/store/apps/details?id=com.dv.adm&hl=en) | Tinggi |
| SAF | Changelog v8.4: adaptasi Android 10 dan perbaikan "Storage Access" | [4PDA](https://4pda.to/forum/index.php?showtopic=280941) | Sedang |
| Latar belakang | Unduh di latar belakang, progress di notifikasi, berhenti otomatis saat baterai rendah, mode hanya Wi-Fi, jadwal | [Play](https://play.google.com/store/apps/details?id=com.dv.adm&hl=en) | Tinggi |
| Intersepsi | Lewat "Complete action using", menu Share, clipboard, dan browser bawaan | [Play](https://play.google.com/store/apps/details?id=com.dv.adm&hl=en) | Tinggi |
| Situs yang butuh login | Editor mengarahkan ke browser bawaan untuk login | [4PDA](https://4pda.to/forum/index.php?showtopic=280941) | Sedang |
| Streaming | m3u8 (v11.0.2), MPEG-DASH dan perbaikan resume (v11.2) | [Telegram ADM News](https://t.me/s/adm_torrent_news) | Sedang |

Izin yang ditampilkan dialog izin Play (tinggi, tetapi bukan manifest lengkap): baca/ubah penyimpanan, akses internet, lihat/ubah koneksi jaringan, lihat/ubah Wi-Fi, jalan saat startup, tampil di atas app lain, getar, cegah perangkat tidur, cek lisensi Play. Sumber: data dialog izin di [halaman Play](https://play.google.com/store/apps/details?id=com.dv.adm&hl=en). Dialog itu tidak menyebut tipe foreground service maupun izin notifikasi; itu bukan bukti bahwa ADM tidak memakainya.

[Inferensi] Izin startup dan "cegah tidur" cocok dengan jadwal, pemulihan setelah reboot, dan wake lock. Pengembang tidak menjelaskan kegunaannya.

Catatan soal "smart multithreading": pengaturan ini disebut dalam posting 4PDA sebagai pembagian file yang "cerdas", tetapi algoritma dan penulis postingnya tidak bisa dipastikan. Jangan dianggap bukti pembagian dinamis.

## Protokol [Std]

- **Range opsional.** Server boleh mengabaikan `Range` dan membalas `200` dengan file utuh. Klien tidak boleh menganggap `Accept-Ranges: bytes` sebagai jaminan, dan boleh mencoba range tanpa header itu. `Accept-Ranges: none` berarti jangan dicoba. ([RFC 9110 §14.2](https://www.rfc-editor.org/rfc/rfc9110.html#section-14.2), [§14.3](https://www.rfc-editor.org/rfc/rfc9110.html#section-14.3))
- **206 harus diperiksa.** Klien wajib membaca `Content-Range`, karena server boleh mengirim lebih sedikit dari yang diminta. ([§15.3.7](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.3.7))
- **Menggabungkan bagian** hanya aman bila semuanya punya strong validator yang sama. ([§15.3.7.3](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.3.7.3))
- **Resume dengan `If-Range`.** Bila validator cocok, server memproses range. Bila tidak, server mengirim file utuh. Weak ETag dilarang di sini. Tanggal `Last-Modified` hanya boleh dipakai bila tidak ada ETag dan tanggalnya tergolong strong. ([§13.1.5](https://www.rfc-editor.org/rfc/rfc9110.html#section-13.1.5), [§8.8.2.2](https://www.rfc-editor.org/rfc/rfc9110.html#section-8.8.2.2))
- **416** berarti range ditolak. Server sebaiknya menyertakan `Content-Range: bytes */<ukuran>`, tetapi klien tidak bisa mengandalkan 416 karena banyak server membalas 200. ([§15.5.17](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5.17))
- **`Retry-After`** memberi tahu berapa lama klien sebaiknya menunggu, misalnya pada 503. ([§10.2.3](https://www.rfc-editor.org/rfc/rfc9110.html#section-10.2.3))
- **HTTP/1.1:** tidak ada batas angka koneksi, tetapi klien diminta konservatif karena tiap koneksi memakai sumber daya server dan bisa memicu kemacetan. ([RFC 9112 §9.4](https://www.rfc-editor.org/rfc/rfc9112.html#section-9.4))
- **HTTP/2:** klien sebaiknya tidak membuka lebih dari satu koneksi ke host dan port yang sama. Request paralel menjadi stream dalam satu koneksi, dan head-of-line blocking di TCP tetap ada. ([RFC 9113 §9.1](https://www.rfc-editor.org/rfc/rfc9113.html#section-9.1), [§1](https://www.rfc-editor.org/rfc/rfc9113.html#section-1))
- [Inferensi] Karena itu, 16 segmen di HTTP/2 tidak sama dengan 16 koneksi TCP. Manfaatnya bisa jauh lebih kecil bila batasnya per koneksi.

## Mekanisme acuan open source

### Chromium (branch main)

- Paralel aktif secara default di Android. ([download_features.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/download/public/common/download_features.cc))
- Default: 3 request termasuk request awal, potongan minimum 1.365.333 byte, dan sisa waktu harus lebih dari 2 detik. Nilai ini bisa diubah lewat field trial. ([parallel_download_utils.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/download/internal/common/parallel_download_utils.cc))
- Syarat paralel: GET lewat HTTP(S), ukuran diketahui dan cukup besar, ada ETag atau Last-Modified yang strong, dan range didukung **atau belum diketahui**. HTTP/2 dan QUIC diizinkan secara default. ([download_job_factory.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/download/internal/common/download_job_factory.cc))
- Request awal langsung mengunduh; request tambahan menyusul. Setiap request tambahan terbuka sampai akhir (`Range: bytes=N-`), sehingga bila satu ditolak, tetangganya bisa mengambil alih. Pembagian dilakukan sekali, tanpa pembagian ulang terus-menerus. Referrer dan mode kredensial asli dibawa; redirect lintas origin ditolak. ([parallel_download_job.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/download/internal/common/parallel_download_job.cc))
- Resume otomatis maksimal 5 kali, memakai `Accept-Encoding: identity`. ([download_item_impl.cc](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/components/download/internal/common/download_item_impl.cc))

### aria2

- Default: `--split=5`, `--max-connection-per-server=1`, `--min-split-size=20M`, `--piece-length=1M`, `--max-tries=5`, `--retry-wait=0`, `--timeout=60`. Akibatnya, dengan satu server, default aria2 hanya memakai satu koneksi. Range di bawah 2 x `min-split-size` tidak dibagi. ([manual aria2c](https://aria2.github.io/manual/en/html/aria2c.html), dibaca dari [aria2c.rst](https://github.com/aria2/aria2/blob/master/doc/manual-src/en/aria2c.rst))
- Pembagian **dinamis**: koneksi yang bebas mencari celah kosong terbesar. Bila celah itu tepat di belakang bagian yang sedang diunduh, pengunduhan mulai dari titik tengahnya. ([BitfieldMan.cc](https://github.com/aria2/aria2/blob/master/src/BitfieldMan.cc))
- State disimpan di file `.aria2` di sebelah file unduhan: ukuran piece, ukuran total, dan bitfield piece yang selesai maupun sedang berjalan. Disimpan tiap 60 detik dan saat berhenti, lalu dihapus setelah selesai. ([technical notes](https://github.com/aria2/aria2/blob/master/doc/manual-src/en/technical-notes.rst))
- Range respons dicocokkan dengan range yang diminta; bila berbeda, unduhan gagal dengan `CANNOT_RESUME`. ([HttpResponse.cc](https://github.com/aria2/aria2/blob/master/src/HttpResponse.cc))
- Alokasi file: `none`, `prealloc` (default), `trunc`, `falloc`. `trunc` hanya mengatur panjang file, tidak memesan ruang disk. ([manual](https://aria2.github.io/manual/en/html/aria2c.html#cmdoption-file-allocation))

## Batas platform Android

| Topik | Aturan | API | Sumber |
|---|---|---|---|
| Tipe foreground service | Wajib dideklarasikan; `dataSync` butuh `FOREGROUND_SERVICE_DATA_SYNC` | target 34+ | [service types](https://developer.android.com/develop/background-work/services/fgs/service-types) |
| Batas `dataSync` | Total 6 jam per 24 jam untuk semua service `dataSync` di app, lalu `onTimeout()`. Hitungan direset saat pengguna membuka app | target 35+ | [timeout](https://developer.android.com/develop/background-work/services/fgs/timeout) |
| Reboot | `dataSync` tidak boleh dimulai dari receiver `BOOT_COMPLETED` | target 35+ | [Android 15](https://developer.android.com/about/versions/15/behavior-changes-15) |
| UIDT job | `setUserInitiated(true)`, izin `RUN_USER_INITIATED_JOBS`, wajib ada syarat jaringan dan notifikasi. Dijadwalkan saat app terlihat atau boleh membuka activity | 34+ | [JobInfo.Builder](https://developer.android.com/reference/android/app/job/JobInfo.Builder#setUserInitiated(boolean)) |
| UIDT dihentikan | Tidak kena kuota App Standby, tetapi sistem tetap bisa menghentikannya. Tombol Stop di Task Manager mematikan proses **tanpa** `onStopJob()`. State harus sudah tersimpan sebelumnya | 34+ | [UIDT](https://developer.android.com/develop/background-work/background-tasks/uidt) |
| UIDT dan reboot | `setPersisted()` termasuk pengaturan yang diizinkan | 34+ | [UIDT](https://developer.android.com/develop/background-work/background-tasks/uidt) |
| Kuota job biasa | Lebih ketat, termasuk job yang berjalan bersama foreground service. Berdampak ke WorkManager, JobScheduler, dan `DownloadManager` | perangkat 36+ | [Android 16](https://developer.android.com/about/versions/16/behavior-changes-all) |
| Notifikasi | `POST_NOTIFICATIONS` adalah izin runtime. Bila ditolak, foreground service tetap terlihat di Task Manager, tetapi tidak di laci notifikasi | 33+ | [izin notifikasi](https://developer.android.com/develop/ui/views/notifications/notification-permission) |
| `MediaStore.Downloads` | Tidak ada di API 28 ke bawah; di sana perubahan media bersama butuh `WRITE_EXTERNAL_STORAGE`. File milik sendiri tidak butuh izin di API 29+ | 29+ | [shared media](https://developer.android.com/training/data-storage/shared/media) |
| `IS_PENDING` | Selama 1, hanya app pemilik yang bisa membuka file. Default kedaluwarsa biasanya 7 hari, lalu **file dihapus otomatis** | 29+ | [MediaColumns](https://developer.android.com/reference/android/provider/MediaStore.MediaColumns#IS_PENDING) |
| Tulis acak | `openFileDescriptor(uri, "rw")` mengisyaratkan file yang bisa di-seek, tetapi implementasi mode bisa berbeda antar provider. Tulis acak lewat path langsung bisa sampai dua kali lebih lambat; disarankan memakai MediaStore API | semua / 30+ untuk path | [ContentResolver](https://developer.android.com/reference/android/content/ContentResolver#openFileDescriptor(android.net.Uri,%20java.lang.String)), [shared media](https://developer.android.com/training/data-storage/shared/media) |
| SAF | Izin folder bertahan setelah reboot bila `takePersistableUriPermission()` dipanggil. Di API 30+ ada folder yang tidak bisa dipilih | 21+ / 30+ | [documents](https://developer.android.com/training/data-storage/shared/documents-files) |
| Pesan ruang disk | `StorageManager.allocateBytes()` memesan ruang di depan; gagal bila alokasi cepat tidak didukung | 26+ | [StorageManager](https://developer.android.com/reference/android/os/storage/StorageManager) |
| Jaringan lokal | App target 37 butuh izin runtime untuk mengakses LAN, jadi unduhan dari NAS/router ikut terdampak [Inferensi] | target 37 | [Android 17](https://developer.android.com/about/versions/17/behavior-changes-17) |

## Implikasi untuk Pov (opsi, bukan keputusan)

Kondisi sekarang: `BrowserController.enqueueDownload` memakai `DownloadManager`, menyimpan ke folder khusus app, dan meneruskan User-Agent serta Cookie. Referer tidak diteruskan.

1. **Jumlah segmen per file**
   - A: 3, seperti Chromium. Ringan untuk server.
   - B: 4-8, bisa diatur pengguna.
   - C: sampai 16, menyamai angka ADM. Risiko ditolak server lebih besar dan manfaatnya di HTTP/2 belum tentu ada.
   - Apa pun pilihannya: pakai ukuran segmen minimum. File kecil tetap satu koneksi.
2. **Cara membagi**
   - A: statis, seperti Chromium. Sederhana, tetapi bagian paling lambat menentukan akhir.
   - B: dinamis, seperti aria2. Lebih merata, tetapi state lebih rumit.
3. **Server tanpa Range**
   - Kirim request awal dengan `Range: bytes=0-`. Bila `206` dengan `Content-Range` benar, tambah segmen. Bila `200`, teruskan sebagai satu aliran tanpa mengulang request.
   - Ukuran tidak diketahui: satu aliran. UI perlu menyebut bahwa pause berarti mulai dari awal bila server tidak mendukung range.
4. **Resume dan pemulihan**
   - Simpan URL akhir, ETag atau Last-Modified, ukuran total, dan offset selesai per segmen. Simpan berkala, bukan hanya saat berhenti, karena proses bisa mati tanpa callback.
   - Catat offset hanya setelah datanya tertulis ke disk.
   - Resume dengan `If-Range`. Bila balasannya `200`, file berubah atau range tidak didukung: mulai ulang, jangan disambung.
   - Tanpa strong validator: mulai ulang (aman), atau lanjut dengan cek ukuran saja (berisiko file rusak).
   - Pakai `Accept-Encoding: identity` agar offset cocok dengan isi file.
5. **Retry**
   - Titik awal: maksimal 5 kali seperti Chromium dan aria2, dengan backoff dan patuh pada `Retry-After`. Tunggu jaringan tanpa menghabiskan jatah retry.
   - Bila segmen tambahan ditolak (misalnya 403, 429, 503), kurangi jumlah segmen sebelum menggagalkan unduhan.
6. **Penyimpanan**
   - A: tulis langsung ke `MediaStore.Downloads` dengan `IS_PENDING=1`. Tanpa salin ulang, tetapi unduhan yang dijeda lebih dari sekitar 7 hari bisa terhapus. Perlu jalur lain untuk API 26-28.
   - B: tulis di folder app, lalu salin ke Downloads. Resume aman dari kedaluwarsa, tetapi butuh ruang sementara dua kali ukuran file.
   - C: folder pilihan pengguna lewat SAF. Tulis acak perlu diuji per provider.
7. **Latar belakang**
   - API 34+: UIDT job. API 26-33: foreground service. Ini dua jalur kode.
   - Alternatif: `dataSync` di semua versi. Lebih sederhana, tetapi terkena batas 6 jam dan tidak bisa mulai saat boot.
   - Setelah reboot: UIDT dengan `setPersisted()`, atau tampilkan sebagai dijeda sampai app dibuka. Perilaku UIDT persisted setelah reboot perlu diuji di perangkat.
8. **Serah terima dari WebView**
   - [`DownloadListener`](https://developer.android.com/reference/android/webkit/DownloadListener) memberi URL, User-Agent, Content-Disposition, MIME, dan ukuran. Referer tidak ada, jadi perlu diambil dari URL halaman tab.
   - Cookie dari [`CookieManager.getCookie(url)`](https://developer.android.com/reference/android/webkit/CookieManager#getCookie(java.lang.String)). Ambil ulang saat resume agar sesi tidak basi, dan jangan simpan cookie di state unduhan.
   - Saat redirect ke host lain, jangan teruskan Cookie host asal; hitung ulang per host.
   - Unduhan hasil POST atau URL sekali pakai bisa gagal bila diminta ulang. `DownloadListener` tidak memberi tahu method. Sediakan pesan gagal yang jelas.

## Tidak didokumentasikan

Tidak ditemukan pernyataan pengembang tentang:
- Pembagian statis atau dinamis, dan algoritma "smart" atau "turbo mode".
- Jumlah bagian default (16 adalah batas yang diiklankan) dan ukuran bagian minimum sekarang.
- Pemakaian `Range`, `If-Range`, ETag, atau penanganan file yang berubah di server.
- Perilaku pasti saat server tanpa Range atau ukuran tidak diketahui.
- Nama, ekstensi, dan format file sementara atau state di versi sekarang.
- Nilai default retry, jeda, dan timeout.
- Perilaku HTTP/2, dan apakah tiap bagian memakai koneksi TCP sendiri.
- Tipe foreground service, UIDT, dan pemulihan setelah reboot.
- Apakah cookie browser luar ikut diterima saat link dikirim ke ADM.

## Batas riset

- Thread [4PDA](https://4pda.to/forum/index.php?showtopic=280941) menjawab HTTP 403. Isinya hanya diketahui dari ringkasan pencarian, jadi kutipan dan penulis tiap posting tidak bisa dicek. Ringkasan itu menyebut Альберт Газетдинов sebagai pengembang, sedangkan Play menampilkan Евгений Тимченко; hubungan keduanya tidak terverifikasi.
- FAQ dalam aplikasi tidak ditemukan versi webnya. Thread XDA dari pengembang juga tidak ditemukan.
- [Grup](https://t.me/adm_torrent) dan [kanal](https://t.me/s/adm_torrent_news) Telegram menyebut diri resmi, tetapi tidak ditautkan dari halaman Play atau situs yang kami baca. Posting terbaru yang terbaca di kanal bertanggal Maret 2022.
- Kode Chromium dan aria2 dibaca dari branch utama pada tanggal akses; nilainya bisa berubah. Tidak ada yang diuji di perangkat.
