# Change log

## 2.0.0

- Warkop Muse Android naik ke v2.0.0, selaras desktop Windows/macOS v2.0; auto-update dari 1.9.14 menerima versi ini.
- Popup Mode aman startup yang sudah ditutup tidak muncul lagi untuk masalah yang sama, termasuk pindah tab dan buka ulang aplikasi; hanya masalah baru yang ditampilkan, dan popup tidak menutupi navigasi bawah.
- Papan Kerja: hal biasa diterapkan otomatis tanpa konfirmasi owner, termasuk laporan info lintas pemilik, blocker tidak ada/selesai, update peran sendiri, status biasa, receipt, dan handoff broadcast yang jelas.
- Konfirmasi owner hanya untuk hal benar-benar penting: take over tidak jelas, perubahan pemilik, keputusan yang membatalkan keputusan aktif, konflik status yang mengubah hasil, file aktif diganti, izin berbagi, atau tindakan yang tidak bisa dibatalkan.
- Hitungan blocker, notifikasi, dan konfirmasi Papan Kerja konsisten dari satu sumber; satu masalah hanya satu kartu.

## 1.9.14

- Perbaikan force close saat baru membuka aplikasi: startup diisolasi per tahap, fitur opsional yang gagal dimatikan sementara, dan daftar akun tetap dibuka.
- Suara bacaan (TTS), telemetri, pemeriksaan update, wake lease, dan tujuan notifikasi tidak lagi bisa menjatuhkan UI utama.
- Layar pemulihan manusiawi dengan log lokal yang bisa disalin, tanpa cookie atau kredensial; data akun, papan, dan sesi tidak dihapus.
- Data Papan Kerja korup ditoleransi per entri: entri rusak dilewati dan salinan aslinya dikarantina, entri valid tetap terbaca.
- Aturan minify release diperkuat untuk enum tersimpan, JSON, dan bridge WebView.

## 1.9.13

- Status antrean satu sumber kebenaran: akun gagal tidak lagi tampil sedang beraksi, tombol Status menghitung yang benar-benar jalan, banner menyebut siapa beraksi sejak kapan, siapa antre, dan siapa gagal.
- Watchdog antrean: akun macet dipulihkan sekali, lalu slot dilepas ke antrean berikutnya dan tugas jadi blocker untuk handoff, tanpa kirim dobel dan tanpa membangunkan luar grup.
- Mode hemat menyesuaikan kapasitas siap di antrean dan label UI; shortcut grup dan penjelasan mode hemat pindah ke panel Status, composer lebih lega.
- Modul Muse Network antar anggota grup dimatikan dari Papan Kerja karena hanya salin teks dan catat status manual; diskusi blocker lewat Ruang Ngopi lokal, data papan lama tetap aman.
- Hitungan blocker ringkasan dan kartu Perlu perhatian sama; UPDATE PAPAN selesai + blocker lanjutan jadi dua fakta terpisah; jargon diganti bahasa manusia.
- Handoff dan take over wajib jelas: pending sampai penerima menerima dengan receipt, pemilik lama tetap bertanggung jawab, rantai pemilik terlihat; "handoff ke semua jalur" dikenali sebagai info ke semua anggota, bukan penerima tidak dikenal.
- Parser memahami penyelesaian blocker (kosong, tidak ada, tidak berlaku, sudah masuk Drive) dan laporan lintas pemilik sebagai info, bukan blocker baru atau take over; update peran sendiri langsung diterapkan; judul tugas "Kosong" disembunyikan.

## 1.9.12

- Halaman Akun tidak lagi membangunkan semua akun; anggota grup dibangunkan bergilir maksimal 3 siap dengan aksi satu per satu saat grup dibuka di Ruang Ngopi.
- Backup Lokal bisa menyertakan cookie sesi login akun dengan opt-in eksplisit, wajib terenkripsi passphrase kuat, agar restore tidak perlu login ulang bila server masih menerima sesi.
- Metadata akun yang dibackup lebih lengkap: nama, pin, urutan, weekly, status, dan pengaturan per akun, digabung per ID tanpa duplikat.

## 1.9.11

- Mode hemat otomatis saat RAM rendah atau baterai di bawah 20%: WebView hangat dikurangi, polling diperlambat, statusnya terlihat di Ruang Ngopi.
- Tombol Jeda Semua dan Lanjutkan untuk antrean aksi tanpa menghapus tugas, outbox, atau papan.
- Prioritas antrean berdasarkan blocker, pemilik tahap, deadline, lalu urutan masuk; pengaman weekly memperingatkan dan menyarankan handoff.
- Ekspor Papan Kerja ke PDF laporan harian lokal dan shortcut grup di layar utama.
- Skor kesehatan WebView per akun: siap, lambat, renderer mati, perlu muat ulang, dengan tindakan pemulihan jelas.
- Handoff ke beberapa Muse dan handle seperti @muse-1 produksi dikenali benar, tidak lagi masuk antre konfirmasi; label pemilik tanpa ID internal dan hitungan konfirmasi konsisten.

## 1.9.8

- Halaman akun yang tertutup sistem untuk menghemat memori sekarang dibuka lagi otomatis dengan batas percobaan dan jeda, tidak lagi nyangkut di layar memulihkan.
- Tombol Muat ulang manual benar-benar membuat ulang halaman bila WebView sudah hancur, dan ada pilihan Kembali ke Akun bila pemulihan gagal.
- Sesi login, draft ketikan, dan pesan antre tetap aman saat halaman dipulihkan; pesan tidak terkirim ulang.
- Prioritas renderer mengikuti halaman yang terlihat, jadi halaman aktif tidak ikut dibunuh sistem lebih dulu.
- Maksimal 3 Muse grup aktif bangun/siap, tetapi aksi berat berjalan satu per satu secara antre agar sistem ringan; antrean berjalan otomatis bergantian sampai semua selesai.

## 1.9.7

- Rak Skill baru di Pengaturan Tim: katalog skill Muse dari GitHub dan penyedia lain dengan penyedia, repo resmi, lisensi, kategori, kegunaan, status jujur, cara pasang, izin data tim, dan risiko.
- Kartu katalog bukan berarti skill terpasang; tidak ada kode pihak ketiga yang diinstal atau dijalankan otomatis di HP.
- Impor dan ekspor manifest skill JSON tervalidasi, HTTPS wajib, field kredensial ditolak, skill impor berstatus belum terverifikasi.
- Blocker bukan jalan buntu: papan menampilkan penghambat, pembuka, sejak kapan, workaround yang tetap dikerjakan, info yang diteruskan, dan batas eskalasi otomatis.
- Kesiapan Muse Network antar anggota grup aktif (opt-in per grup): kartu status per pasangan, undangan disiapkan, paket diskusi blocker otomatis, receipt dan keputusan hasil diskusi kembali ke papan; koneksi tidak diklaim otomatis karena persetujuan tetap di pemilik akun.
- Semua akun anggota grup aktif wajib memperbarui bagian papannya (antre, pending, dikerjakan, blocker, review, selesai, handoff, file, bukti, keputusan, workaround) lewat update terstruktur atau bahasa natural; luar grup tidak bisa mengubah papan.

## 1.9.6

- Pesan grup dan handoff tersimpan dulu di outbox lokal dengan ID unik dan receipt penerimaan, jadi tidak hilang saat aplikasi tertutup atau WebView blank dan retry tidak mengirim dobel.
- Tugas baru yang mirip tugas berjalan diperingatkan di antrean konfirmasi agar tidak dobel produksi; tugas pemilik yang diam lama bisa diambil alih wajib alasan tercatat.
- Anggaran bangun per pasangan Muse dan per grup menahan mention beruntun di Papan Kerja, bisa dilepas bertahap atau manual, akun luar grup tetap tidak dibangunkan.
- Backup terenkripsi Papan Kerja, grup, dan metadata akun tanpa cookie sesi, dengan pratinjau serta pilihan gabung tanpa duplikat atau ganti.
- Blocker dan konfirmasi tetap notifikasi langsung, pembaruan lain masuk digest ringkasan harian Papan Kerja.

## 1.9.5

- Pencarian pesan fleksibel di sebelah tombol + Grup; pencarian akun dan sort Pin satu baris ringkas.
- Chip Semua langsung men-tag tiap anggota grup tanpa tag @semua yang dobel.
- Tiap akun punya warna bubble dan nama sendiri yang konsisten agar balasan bersamaan mudah dibedakan.
- Jam lokal hidup di header tab Akun dan tombol lampiran sejajar kolom composer.
- WebView lebih ringan: batas hangat sesuai RAM lebih ketat, renderer background diturunkan prioritasnya, observer dan polling diperlambat.

## 1.9.1

- Papan Satu Meja terisi otomatis dari chat Ruang Ngopi grup aktif, per grup.
- Konektor Google Drive dihapus; file bersama tersimpan lokal di aplikasi.
- Halaman blank setelah lama idle terdeteksi dan dipulihkan terkontrol.
- Agen grup aktif dijaga bangun selama tugas berjalan; luar grup wajib tidur.
- Update ambigu atau konflik masuk antrean konfirmasi, tidak mengubah papan diam-diam.
- Satu Meja disederhanakan jadi satu papan otomatis; pengaturan tim terpisah.
- Notifikasi blocker menampilkan frasa lengkap dan membuka papan terkait.
- Tombol tambah akun pindah ke header tab Akun; daftar akun ringkas mudah dipindai.

## 1.9.0

- Satu Meja: papan kerja bersama Team Workspace untuk semua Muse, sumber kebenaran tugas, pemilik, status, file, keputusan terakhir, dan bukti selesai.
- Workflow tim antre, dikerjakan, review, selesai/blocker dengan template Riset, Produksi, Review, Upload, handoff antar-Muse, dan kartu peran + jurnal update tiap Muse.
- Konektor Satu Meja untuk Google Drive bersama tim lewat pemilih folder Android, versi file terkunci, receipt otomatis, dan Rak Konektor berisi konektor bawaan + katalog pihak ketiga dengan status jujur.
- Kunci editor per tugas/permukaan, izin berbagi data tim, persetujuan sekali tugas rutin, dan notifikasi terfilter.

## 1.8.5

- Tombol @ dobel di sebelah lampiran dihapus; cukup chip @semua dan mention anggota, kolom ketik jadi lebih lega.

## 1.8.4

- Kolom ketik Ruang Ngopi tidak lagi tertutup navigasi bawah setelah keyboard ditutup.
- Pesan @semua dan mention banyak akun terkirim normal, tidak lagi ditolak verifikasi composer.
