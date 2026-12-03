# Mirai Whitelist (berbasis LADB)

> Build kustom dari [LADB oleh tytydraco](https://github.com/tytydraco/LADB) (lisensi BSD 3-clause,
> lihat `LICENSE`) untuk pemakaian pribadi. Kode asli LADB dan kredit tetap milik Tyler Nijmeh.
> Build ini BUKAN untuk Google Play Store (sesuai lisensi LADB).

## Kenapa aplikasi ini dibuat?

Notifikasi DANA, ShopeePay, SeaBank, dan aplikasi lain sering telat atau tidak masuk saat layar HP
mati. Penyebabnya adalah Doze Android yang menahan push FCM lewat Google Play Services saat HP
tidak dipakai. Aplikasi ini menambahkan aplikasi-aplikasi penting ke daftar putih (whitelist) Doze,
supaya notifikasi langsung masuk walau layar mati.

Catatan penting: whitelist tersimpan di **sistem Android**, bukan di aplikasi ini. Menghapus aplikasi
ini tidak menghapus whitelist — hanya perintah `dumpsys deviceidle whitelist -<paket>` atau reset
pabrik yang menghapusnya.

## Perubahan dibanding LADB asli

- Nama aplikasi "Mirai Whitelist", applicationId `app.miraipedia.whitelist`
- Tombol "Whitelist Semua": me-whitelist semua aplikasi terpasang dari Doze Android
  (`dumpsys deviceidle whitelist`) plus Google Play Services, lalu memverifikasi 4 aplikasi
  penting (DANA, ShopeePay, SeaBank, Google Play Services)
- Tombol "Hanya Yang Penting": hanya me-whitelist 6 paket penting — Google Play Services
  (`com.google.android.gms`), Google Services Framework (`com.google.android.gsf`), DANA
  (`id.dana`), ShopeePay (`com.shopeepay.id`), SeaBank (`id.co.bankbkemobile.digitalbank`),
  dan Mirai Forwarder (`com.karuhundeveloper.notification`)
- Tombol cepat per aplikasi untuk DANA, ShopeePay, SeaBank, dan Google Play Services
- Koneksi manual IP:port (kalau pairing otomatis gagal menemukan port ADB)
- Status koneksi ADB yang jujur: tombol whitelist nonaktif kalau belum terhubung ke shell ADB asli
- Semua label berbahasa Indonesia

# LADB

Shell ADB lokal untuk Android!

# Cara kerjanya

LADB menyertakan server ADB di dalam library aplikasi. Normalnya, server ini tidak bisa terhubung ke
perangkat sendiri karena butuh koneksi USB aktif. Namun, fitur Wireless Debugging di Android
memungkinkan server dan klien saling berbicara secara lokal.

# Persiapan awal

Gunakan layar belah (split-screen) atau jendela pop-out untuk membuka LADB dan Pengaturan secara
bersamaan. Ini karena Android akan membatalkan informasi pairing kalau dialognya ditutup. Tambahkan
koneksi Wireless Debugging, lalu salin kode pairing dan port ke LADB. Biarkan kedua jendela tetap
terbuka sampai dialog Pengaturan menutup sendiri.

# Masalah

Sayangnya LADB saat ini tidak kompatibel dengan Shizuku. Artinya, kalau Shizuku terpasang, LADB
biasanya gagal terhubung dengan benar. Kamu harus menghapus Shizuku dan me-reboot HP untuk memakai
LADB.

# Pemecahan masalah

Sebagian besar error bisa diperbaiki dengan menghapus data aplikasi LADB, menghapus semua koneksi
Wireless Debugging dari Pengaturan, lalu me-reboot HP.

# Lisensi

Lisensinya sebagian besar permisif, hanya saja tidak mengizinkan build tidak resmi dirilis ke
Google Play Store.

# Dukungan

Masih bingung? Kirim email ke tylernij+LADB@gmail.com.

Kami juga punya server Telegram di sini: https://t.me/ladb_support.

# Kebijakan privasi

LADB tidak mengirim data perangkat apa pun ke luar aplikasi. Datamu tidak dikumpulkan atau diproses.
