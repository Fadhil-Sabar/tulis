# Changelog

Format mengikuti [Keep a Changelog](https://keepachangelog.com/id-ID/1.1.0/) dan versi mengikuti [Semantic Versioning](https://semver.org/lang/id/).

## [Unreleased]

## [0.5.3] - 2026-12-27

### Diperbaiki
- Peta mini pada kanvas tak terbatas tidak lagi bergeser liar saat ditekan atau diseret, tetap terpotong di dalam bingkai, dan ikut diperbarui saat tombol Pusatkan, reset zoom, atau ukuran kanvas berubah.
- Sentuhan telapak tangan saat menulis dengan stylus tidak lagi ikut menggeser peta mini atau mengganggu gestur kanvas.

## [0.5.2] - 2026-12-19

### Diubah
- Halaman dibuka dan disimpan jauh lebih cepat, terutama pada notebook tebal dan halaman yang penuh tulisan.
- Menghapus, mengurungkan, dan memindahkan goresan hanya menggambar ulang bagian yang berubah, bukan seluruh halaman.
- Geser cepat melewati banyak halaman tidak lagi memuat halaman yang sudah terlewat, dan geser di mode Infinite tidak menggambar ulang semua goresan.
- Panel halaman di tablet hanya menyiapkan halaman yang terlihat, sehingga notebook dengan ratusan halaman lebih ringan saat dibuka.
- Thumbnail di beranda disimpan lebih lama di memori sehingga tidak dimuat ulang setiap kali digulir.

## [0.5.1] - 2026-12-14

### Diperbaiki
- Jika penyimpanan gagal saat keluar dari editor, kamu bisa mencoba lagi atau tetap di editor.
- Urungkan dan ulangi tetap tersedia untuk maksimal 12 halaman yang sudah keluar dari tampilan, selama memori mencukupi.
- Penyimpanan halaman lebih aman jika proses simpan terganggu, dan gambar pratinjau dibuat dari salinan catatan.
- Kanvas melepas cache saat halaman tidak lagi digunakan atau sistem kekurangan memori. Penghapus dan laso kini lebih ringan pada halaman dengan banyak goresan.
- Daftar notebook, folder, dan jumlah sampah dimuat tanpa menahan tampilan. Peta mini menghitung ulang batas isi hanya saat catatan berubah.
- Font tulisan tetap tampil di Android 8.0 dan 8.1.

## [0.5.0] - 2026-12-02

### Ditambahkan
- Filter objek untuk alat Pilih: Tulisan, Teks, dan Gambar bisa dinyalakan atau dimatikan lewat ketuk ulang tombol Pilih di ponsel dan tablet, atau lewat panel samping tablet. Minimal satu filter selalu aktif.
- Ketuk diam pada tumpukan objek saat seleksi aktif memindahkan seleksi ke objek berikutnya di bawahnya.

### Diperbaiki
- Laso kecil di atas gambar tidak lagi ikut memilih gambar tersebut; gambar baru terpilih jika laso melingkupi minimal tiga dari empat sudutnya, termasuk gambar yang diputar.

## [0.4.1] - 2026-12-01

### Diperbaiki
- Sisipkan gambar tidak lagi gagal pada berkas yang hanya bisa dibaca sekali, foto berukuran sangat besar, atau halaman yang belum dimuat.

## [0.4.0] - 2026-11-25

### Ditambahkan
- Gestur ketuk 2 atau 3 jari dapat diatur (Urungkan, Ulangi, toggle penghapus, alat sebelumnya, atau alat tertentu) dari menu Gestur
- Tombol hapus pada bentuk yang masih aktif
- Sisipkan gambar ke catatan, lalu geser, ubah ukuran, putar, atau hapus lewat alat Pilih
- Alat Pilih bisa menduplikat goresan, teks, dan gambar yang dipilih.
- Tombol belakang dan depan pada stylus bisa diatur untuk urungkan, ulangi, ganti alat, atau aksi lain dari menu Gestur.
- Alat Pilih bisa mengganti warna goresan dan teks yang dipilih.

### Diubah
- Format halaman v3 untuk halaman bergambar (halaman tanpa gambar tetap v2; notebook bergambar tidak bisa dibuka Tulis versi lama)

### Diperbaiki
- Kertas lanskap tidak lagi berubah jadi potret saat layar perangkat diputar

## [0.3.0] - 2026-11-21

### Ditambahkan
- Tool Bentuk: garis, panah, kotak, elips, dan segitiga. Bentuk baru bisa digeser dan diubah ukurannya sebelum menyentuh area lain. Bentuk yang masih aktif juga bisa diputar.
- Goresan pena, spidol, atau stabilo yang ditahan sebentar di akhir dirapikan menjadi garis, panah, kotak, elips, atau segitiga.
- Alat Pilih: lasso atau ketuk untuk memilih goresan dan teks, lalu geser, ubah ukuran lewat sudut, putar, atau hapus.
- Spesifikasi format arsip .tulis v2 di docs/format.md dan berkas contoh di docs/fixtures/

### Diubah
- Format halaman kini versi 2 yang netral platform agar bisa dibaca aplikasi iOS; notebook lama dimigrasikan otomatis di latar belakang. Arsip baru tidak bisa dibuka Tulis versi lama

## [0.2.0] - 2026-11-07

### Ditambahkan
- Dialog Notebook baru memiliki pilihan gaya kertas dan jarak; nilai awalnya mengikuti notebook terakhir yang dibuat
- Warna pena, spidol, dan stabilo diingat di seluruh aplikasi

### Diubah
- Pulihkan dari vault: pilih beberapa notebook sekaligus, hanya daftar yang bergulir; notebook yang berbeda dari perangkat disimpan sebagai salinan dan pengguna diberi tahu
- Dialog ekspor: pilih halaman mana saja dengan pratinjau; PNG beberapa halaman disimpan satu file per halaman ke folder pilihan
- Stabilo kini digambar di bawah tulisan, termasuk di thumbnail dan hasil ekspor

## [0.1.0] - 2026-11-07

### Ditambahkan
- Notebook mode kanvas tak hingga dan mode halaman (gulungan vertikal, peta mini, tambah/pindah/hapus halaman)
- Gaya kertas dan orientasi halaman potret/lanskap, dapat diubah dari dialog Kertas
- Pena, spidol, stabilo dengan slider ketebalan; pengaturan font dan zoom antarmuka dengan input angka
- Tata letak tablet
- Folder bersarang, tempat sampah, dan urungkan hapus
- Ekspor PDF (vektor) dan PNG
- Cadangan ke Obsidian vault lewat SAF dalam arsip `.tulis`, serta Auto Backup Android
- Publikasi catatan sebagai `.md` dan PNG ke vault, ganti nama catatan, penyelesaian konflik
- Pulihkan notebook dari vault dan hapus dari vault

[Unreleased]: https://github.com/Fadhil-Sabar/tulis/compare/v0.5.3...HEAD
[0.5.3]: https://github.com/Fadhil-Sabar/tulis/compare/v0.5.2...v0.5.3
[0.5.2]: https://github.com/Fadhil-Sabar/tulis/compare/v0.5.1...v0.5.2
[0.5.1]: https://github.com/Fadhil-Sabar/tulis/compare/v0.5.0...v0.5.1
[0.5.0]: https://github.com/Fadhil-Sabar/tulis/compare/v0.4.1...v0.5.0
[0.4.1]: https://github.com/Fadhil-Sabar/tulis/compare/v0.4.0...v0.4.1
[0.4.0]: https://github.com/Fadhil-Sabar/tulis/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/Fadhil-Sabar/tulis/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/Fadhil-Sabar/tulis/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/Fadhil-Sabar/tulis/releases/tag/v0.1.0
