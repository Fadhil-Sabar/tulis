# Regresi storage dan editor

Dokumen ini mencatat pemeriksaan manual setelah perubahan storage/editor. Profiling memakai ADB dan tidak membuka aplikasi atau mengubah data notebook. Jalankan pada device/emulator yang memang disiapkan untuk pengujian.

## Profil frame dan memori

Siapkan device dengan USB debugging, buka Tulis, lalu buka notebook dan halaman editor yang akan diuji. Dari root repo jalankan:

```bash
rtk ./scripts/profile_editor.sh
```

Package default adalah `io.github.fadhil_sabar.tulis.debug`. Berikan package lain sebagai argumen pertama, dan direktori hasil sebagai argumen kedua. Untuk memilih satu device, set `ADB_SERIAL`.

Script memastikan proses app berjalan, mencetak API level, mereset penghitung `gfxinfo`, lalu menunggu sampai skenario selesai. Simpan layar editor di foreground selama pengukuran. Tekan Enter untuk mengambil framestats dan `dumpsys meminfo`. Ringkasan menampilkan p95 durasi frame dan jumlah frame di atas 16.7 ms dan 33.3 ms. File mentah disimpan bersama di direktori output agar bisa dibandingkan antar build.

Parser dapat diverifikasi tanpa device atau dependency tambahan:

```bash
rtk python3 scripts/parse_gfxinfo.py --self-test
```

Jalankan skenario yang sama sebelum dan sesudah perubahan. Catat device, API level, jumlah halaman, jumlah stroke perkiraan, durasi, hasil simpan, dan path output. Hindari membandingkan hasil dari device atau beban kerja yang berbeda.

## Skenario regresi

- **Notebook panjang:** buka notebook salinan dengan setidaknya 300 halaman, pindah cepat ke halaman awal, tengah, dan akhir, lalu edit dan simpan beberapa halaman. Pastikan indikator halaman benar, isi tetap setelah keluar dan buka ulang, dan tidak ada halaman tertukar.
- **Insert/delete:** sisipkan halaman di awal, tengah, dan akhir. Hapus halaman di posisi yang sama. Uji undo delete, tunggu semua penyimpanan selesai, lalu buka ulang notebook dan periksa isi serta thumbnail di sekitar posisi yang berubah.
- **Kegagalan storage:** jalankan unit test `PageFileTransactionTest` untuk mensimulasikan proses berhenti setelah perubahan file dan kegagalan membuat backup. Pada device, jangan memenuhi storage. Jika tersedia emulator disposable, gunakan volume data dengan ruang terbatas, picu kegagalan simpan pada salinan notebook, pastikan status gagal muncul, proses aplikasi tetap hidup, lalu pulihkan ruang dan verifikasi data notebook lama masih bisa dibuka.
- **API 26:** jalankan skenario notebook panjang dan insert/delete di emulator atau device API 26. Pastikan atomic replace fallback, restore jurnal, serta baca/tulis thumbnail berhasil.
- **Stylus:** pada tablet pemilik, gambar garis cepat, garis lambat, dan beberapa stroke bertekanan, pindah halaman saat autosave berlangsung, lalu kembali dan pastikan stroke, posisi, dan undo tetap benar. Verifikasi manual ini memerlukan stylus fisik.

## Catatan hasil

Simpan catatan singkat per run:

```text
Build:
Device / API:
Notebook / jumlah halaman:
Skenario:
Frame p95:
Frame > 16.7 ms / > 33.3 ms:
Memori total (lihat meminfo.txt):
Hasil simpan dan buka ulang:
Catatan:
```

Profil script belum dijalankan pada device dalam sesi implementasi. Skenario stylus dan API 26 tetap perlu diverifikasi pada hardware/emulator terkait.
