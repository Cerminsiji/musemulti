<div align="center">

<img src="app/src/main/res/drawable-nodpi/ic_muse_mascots.png" alt="Logo para Muse ngopi bareng di Warkop Muse" width="160">

# Warkop Muse

**Ngopi bareng, kerja bareng.**

Aplikasi Android multi-akun untuk [muse.ai](https://muse.ai) dengan identitas visual warkop yang hangat: krem, cokelat kopi, karamel, dan hijau tua.

[![Versi](https://img.shields.io/badge/versi-1.8.2-brown)](https://github.com/Cerminsiji/musemulti/tree/build-apk)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-green)](#cara-instal)
[![Lisensi](https://img.shields.io/badge/lisensi-MIT-blue)](LICENSE)

[Unduh dari Releases](https://github.com/Cerminsiji/musemulti/releases) ·
[Source branch `build-apk`](https://github.com/Cerminsiji/musemulti/tree/build-apk)

</div>

| | |
|---|---|
| Package | `com.cerminsiji.warkopmuse` |
| Versi | `1.8.2` (`versionCode 26`) |
| Android minimum | 8.0 / API 26 |
| Target SDK | 34 |
| Nama file APK rilis | `Warkop Muse 1.8.2 signed.APK` (GitHub dapat menampilkannya sebagai `Warkop.Muse.1.8.2.signed.APK`) |

## Tentang

Warkop Muse menjalankan beberapa akun Muse dalam satu aplikasi Android. Setiap akun memakai profil WebView terpisah, sehingga sesi login antar-akun tidak tercampur selama WebView perangkat mendukung multi-profile.

Fitur grupnya bernama **Ruang Ngopi**: beberapa grup lokal, masing-masing dengan anggota akun Muse pilihan sendiri. Memilih satu grup otomatis mengaktifkan semua anggotanya. Pesan tiap grup disimpan di perangkat sendiri, bukan di server bersama.

## Fitur utama

### Multi-akun muse.ai

- Profil WebView terpisah per akun, dengan sesi/cookie masing-masing.
- Tambah, edit nama, avatar foto/ikon, dan warna akun.
- Pencarian akun, filter **Pin**, pin/favorit akun, dan urutan **Pin dulu / Terbaru dibuka / Nama A–Z / Paling sering**.
- Indikator akun aktif, loading, unread, dan approval.
- Anti-blank saat pindah akun, watchdog pemulihan halaman, serta overlay error dengan tombol **Coba Lagi** dan **Beranda**.
- Unduhan `blob:`, `data:`, dan `https:` dari WebView ke folder Downloads dengan nama/ekstensi yang benar.
- Upload file/gambar dari pemilih file WebView.
- Izin kamera/mikrofon WebView hanya diteruskan untuk origin `muse.ai`; skema tautan berbahaya seperti `file:`, `content:`, dan `javascript:` diblokir.

### Ruang Ngopi multi-group lokal tanpa pihak ketiga

- Buat banyak grup, pilih anggota akun untuk tiap grup, edit nama/warna/ikon/anggota, atau hapus grup. Grup aktif terakhir tersimpan.
- Saat grup dipilih atau dibuka, **semua anggota otomatis disiapkan bertahap**: statusnya terlihat sebagai Menyiapkan, Siap, Siap • bergiliran, Belum login, atau Gagal. Bila anggota lebih banyak dari batas WebView hangat, mereka diproses bergiliran dan tetap diprioritaskan saat di-tag, bukan dilewati diam-diam.
- Riwayat pesan, mention, `@semua`, pencarian, salin/hapus/ekspor pesan, dan notifikasi bekerja per grup. `@semua` berarti semua anggota grup aktif.
- Pesan tiap grup disimpan lokal di perangkat sebagai JSON privat aplikasi, maksimum 500 pesan per grup. Room lama otomatis dimigrasikan menjadi grup pertama **Ruang Ngopi** tanpa menghapus riwayat.
- **Tidak ada Cloudflare Worker, server ruang bersama, room token, client key, atau endpoint transkripsi pihak ketiga** untuk chat grup.
- Estafet tugas hanya melalui WebView `muse.ai` milik anggota yang di-tag. Akun non-anggota boleh tidur untuk menghemat RAM; WebView anggota grup aktif dilindungi dari eviction oleh akun lain.
- Nama grup bisa diganti dari dialog edit grup atau judul grup (maksimal 40 karakter). Mengganti nama/anggota tidak mengubah riwayat pesan grup tersebut.
- Notifikasi lokal saat balasan grup selesai dan pengguna tidak sedang melihat grup. Tanpa server push pihak ketiga.
- Call push-to-talk dengan TTS lokal untuk anggota grup aktif. Dikte suara hanya memakai pengenalan suara on-device bila tersedia; bila tidak tersedia, aplikasi meminta pengguna mengetik manual.
- Composer Ruang Ngopi punya chip **@semua** yang menonjol plus chip mention tiap anggota: ketuk untuk menyisipkan mention tepat di posisi kursor tanpa duplikat, ketuk lagi pada chip aktif untuk menghapusnya. Chip penerima terpilih juga menampilkan `@semua (N)` yang bisa dihapus.
- **Template tugas** Riset / Produksi / Review / Upload menyisipkan instruksi siap isi di posisi kursor, dan panel **Status tugas** menunjukkan per akun: Mengerjakan, Di call, Terpilih, atau penanda lokal Menunggu/Selesai/Gagal.
- Indikator voice note (titik berdenyut, gelombang suara, transkrip parsial, timer) dan call (peserta, durasi, siapa yang bicara, jawaban Muse dibacakan) terlihat langsung di composer. Tombol **Bangunkan grup** tersedia di Ruang Ngopi dan Monitor.

### Tampilan dan kenyamanan

- Logo baru lima karakter Muse di warkop—ada yang ngopi, bertukar pendapat, dan jaga warkop—dipakai di launcher, splash screen “Ngopi bareng, kerja bareng”, dan animasi loading Muse ngopi.
- Tema **Sistem / Terang / Gelap** dengan palet warkop.
- Navigasi bawah selalu berlabel: **Akun, Monitor, Grup, Pengaturan**.

### Backup, hemat RAM, dan update

- Backup/impor lokal (JSON) untuk konfigurasi akun, pengaturan, semua grup Ruang Ngopi beserta anggota dan riwayat pesannya. Backup **tidak** berisi password, cookie, token, atau file avatar.
- **Backup terenkripsi opsional**: ekspor dilindungi passphrase (AES-256-GCM, kunci dari PBKDF2-HMAC-SHA256 120.000 iterasi, salt/IV acak per file). Passphrase tidak disimpan di perangkat; lupa passphrase berarti backup tidak bisa dipulihkan.
- **Backup terjadwal** Harian/Mingguan: aplikasi mengingatkan ekspor saat dibuka bila sudah waktunya dan menampilkan backup terakhir/berikutnya di Pengaturan. Ini pengingat saat aplikasi dibuka, bukan ekspor latar belakang otomatis.
- **Restore aman**: impor (biasa maupun terenkripsi) selalu menampilkan ringkasan isi backup—jumlah akun, grup, dan pesan—dan hanya diterapkan setelah konfirmasi eksplisit. Sesi login tidak ikut dipulihkan.
- Pengaturan hemat RAM: batas 1–4 WebView hangat, tidur otomatis 15 detik–5 menit, dan bersihkan cache WebView tanpa menghapus login. Mode **RAM pintar** Hemat/Seimbang/Performa mengatur keduanya sekaligus, dengan peringatan bila RAM HP mulai penuh/kritis.
- Tab **Monitor** punya dashboard **Kesehatan Akun**: jumlah Siap, Menyiapkan, Tidur, Belum login, Renderer mati, dan Gagal bangun, plus RAM hangat per akun, aksi Bangunkan/Login/Pulihkan, dan tombol Bangunkan grup.
- Update checker membaca GitHub Releases repo ini; cek otomatis saat aplikasi dibuka bisa dimatikan, tombol cek manual tetap tersedia, dan changelog rilis ditampilkan di Pengaturan. Sejak 1.7.1 updater hanya menerima HTTPS ke host GitHub dan asset `Warkop Muse <versi> signed.APK` atau bentuk ternormalisasi GitHub `Warkop.Muse.<versi>.signed.APK`, lalu memverifikasi ukuran, SHA-256 (bila tersedia), package, `versionCode`, `versionName`, dan sertifikat signer sebelum menawarkan pemasangan. Tag dan Release dibuat otomatis oleh workflow rilis setiap push ke branch `build-apk` (lihat [Rilis dan auto-release](#rilis-dan-auto-release)); **auto-update aktif** setelah Release latest bertanda tangan persisten pertama terbit, sebelum itu aplikasi menampilkan pesan belum ada release.
- Halaman **Tentang & Diagnostik**: versi, package, potongan signer SHA-256, versi WebView, dukungan multi-profile, kesehatan akun (hitungan saja), RAM/mode RAM, status grup/tugas/call, status backup, ruang bebas, serta tombol **Salin** dan **Bagikan** laporan satu ketuk. Laporan tidak berisi label akun, nama grup, password, cookie, token, passphrase, atau isi chat.

## Cara instal

1. Unduh file APK dari [Releases](https://github.com/Cerminsiji/musemulti/releases). Nama file rilis mengikuti format `Warkop Muse <versi> signed.APK`, contohnya `Warkop Muse 1.8.2 signed.APK` (GitHub dapat menormalisasi spasi menjadi titik), disertai file `.sha256` pendamping. Selama Release bertanda tangan persisten pertama belum diterbitkan, halaman Releases bisa masih kosong dan belum ada APK yang bisa diunduh dari sana.
2. Buka file `.APK` tersebut di HP Android 8.0 atau lebih baru.
3. Bila diminta, izinkan **“Pasang aplikasi tidak dikenal”** untuk aplikasi yang membuka file APK (mis. File Manager atau browser).
4. Ketuk **Pasang**, lalu buka Warkop Muse dan tambahkan akun Muse pertamamu.

Catatan: artifact di tab **Actions** GitHub berbentuk ZIP dan bukan file instalasi langsung. Untuk instalasi, gunakan file `.APK` dari **Releases**.

### Transisi tanda tangan (signing)

Versi debug awal (1.4.9/1.5.0) ditandatangani debug key runner GitHub yang bisa berubah tiap build. Mulai 1.5.1, APK ditandatangani **keystore persisten** yang sama untuk rilis berikutnya.

Karena tanda tangannya berbeda, APK 1.5.1 dan sesudahnya **tidak bisa menimpa** instalasi debug lama. Uninstall Warkop Muse versi debug lama sekali, lalu pasang versi bertanda tangan persisten. Data lokal aplikasi lama bisa hilang saat uninstall. Setelah itu, update berikutnya dengan keystore yang sama dan `versionCode` lebih tinggi bisa menimpa normal. Lewat auto-update di aplikasi baru bisa setelah Release latest bertanda tangan persisten diterbitkan (lihat bagian Update).

## Update dan auto-update

Aplikasi memeriksa rilis terbaru di [GitHub Releases Cerminsiji/musemulti](https://github.com/Cerminsiji/musemulti/releases).

Workflow rilis membuat tag dan Release secara otomatis dari push branch `build-apk`, jadi tidak ada tag atau target branch yang perlu dibuat manual. Auto-update bekerja setelah Release latest non-draft/non-prerelease bertanda tangan keystore persisten pertama terbit; sebelum itu pemeriksaan update menampilkan pesan bahwa belum ada release.

Bila Release seperti itu sudah ada dan versinya lebih baru, aplikasi menawarkan unduhan APK-nya; pemasangan tetap memerlukan persetujuan pengguna di Android. Sejak 1.7.1 updater bersikap fail-closed:

- Hanya HTTPS ke host GitHub (`api.github.com`, `github.com`, `objects.githubusercontent.com`, `release-assets.githubusercontent.com`); redirect dibatasi dan tidak boleh turun ke HTTP atau host lain.
- Hanya asset `Warkop Muse <versi> signed.APK` atau bentuk ternormalisasi GitHub `Warkop.Muse.<versi>.signed.APK` sesuai tag `v<versi>` yang diterima; file `.apk` lain di rilis yang sama diabaikan.
- File `.sha256` pendamping diambil bila ada. Bila rilis tidak menyediakannya, aplikasi menyatakannya apa adanya di catatan rilis dan tetap memverifikasi APK-nya.
- Sebelum installer dibuka: ukuran file harus sama dengan asset GitHub, SHA-256 harus cocok bila tersedia, package harus `com.cerminsiji.warkopmuse`, `versionCode` harus lebih baru dari yang terpasang, `versionName` harus cocok dengan tag, dan sertifikat signer harus sama persis dengan aplikasi terpasang. File yang gagal salah satu pemeriksaan dibuang dan tidak ditawarkan.
- Unduhan bisa dibatalkan; file parsial dihapus, dan APK lama di cache tidak dipasang tanpa verifikasi ulang.

Agar update bisa menimpa instalasi lama, tiga syarat harus terpenuhi:

1. Package sama: `com.cerminsiji.warkopmuse`.
2. `versionCode` lebih tinggi dari versi terpasang.
3. Signing key sama (keystore persisten).

## Build lokal

Prasyarat: JDK 17 dan Android SDK 34.

```bash
git clone -b build-apk https://github.com/Cerminsiji/musemulti.git
cd musemulti
./gradlew assembleDebug
```

APK debug berada di `app/build/outputs/apk/debug/app-debug.apk`. APK debug hanya untuk pengujian; debug key lokal/runner bisa berbeda dari keystore rilis, sehingga mungkin tidak bisa menimpa instalasi rilis.

Build rilis bertanda tangan persisten memerlukan keystore sendiri. Salin `keystore.properties.example` menjadi `keystore.properties` lokal (jangan commit file ini atau keystore-nya), isi path dan kredensial keystore milikmu, lalu:

```bash
./gradlew assembleRelease
```

## Rilis dan auto-release

Workflow gabungan [`.github/workflows/warkop-muse.yml`](.github/workflows/warkop-muse.yml) adalah **auto tag + auto release**: setiap push ke branch `build-apk` memicunya, versi dibaca dari `app/build.gradle.kts`, tag `v<versionName>` dan target commit dibuat otomatis dari commit yang memicu workflow. Jalur lama tetap tersedia: push tag `v*` manual, atau **workflow_dispatch** dengan input tag opsional (kosong berarti otomatis).

Urutan rilis versi berikutnya:

1. Naikkan `versionName` dan `versionCode` di `app/build.gradle.kts`, lalu push ke branch `build-apk`. Itu saja; tidak perlu membuat tag atau memilih target branch manual.
2. Pastikan empat GitHub Secrets signing sudah terpasang (lihat di bawah). Tanpa itu workflow gagal sebelum tag/Release dibuat.
3. Workflow memeriksa tag/Release versi tersebut: bila sudah lengkap, workflow berhenti sukses tanpa duplikat dan tanpa menimpa asset. Bila tag sudah ada menunjuk commit lain, workflow gagal dan tidak memindahkan tag; naikkan versi untuk rilis baru.
4. Workflow membangun APK `assembleRelease`, memverifikasi package, `versionCode`, `versionName`, tidak debuggable, dan sertifikat signer keystore persisten, lalu menamainya `Warkop Muse <versi> signed.APK` beserta file `.sha256` (GitHub menormalisasi spasi nama asset menjadi titik, dan workflow/updater menerima kedua bentuk).
5. Release dibuat sebagai draft dulu dengan judul `Warkop Muse <versi>`, asset diverifikasi, baru diterbitkan sebagai latest non-draft/non-prerelease. Kegagalan upload meninggalkan draft (bukan latest kosong) yang diperbaiki run berikutnya.
6. Update checker di aplikasi membaca release latest tersebut dan mencari asset `Warkop Muse <versi> signed.APK` atau bentuk ternormalisasi GitHub `Warkop.Muse.<versi>.signed.APK` beserta `.sha256`-nya.

GitHub Secrets yang dibutuhkan di **Settings → Secrets and variables → Actions** (nama saja; jangan pernah commit nilai secret, keystore, atau password ke repo):

- `WARKOP_KEYSTORE_BASE64`
- `WARKOP_KEYSTORE_PASSWORD`
- `WARKOP_KEY_ALIAS`
- `WARKOP_KEY_PASSWORD`

Tanpa keempat secrets itu, workflow **gagal dan tidak menerbitkan release apa pun** (fail-closed). Tidak ada fallback APK debug-signed, karena debug key runner bisa berubah dan APK seperti itu tidak bisa menimpa instalasi bertanda tangan persisten.

## Catatan versi 1.8.1

- Perbaikan nama asset GitHub Release: spasi pada `Warkop Muse <versi> signed.APK` dinormalisasi GitHub menjadi titik; workflow dan update checker menerima kedua bentuk tanpa melemahkan verifikasi package, versi, SHA-256, dan signer.
- Draft `v1.8.0` yang gagal publish tidak menjadi latest; rilis perbaikan diterbitkan sebagai `v1.8.1` agar pengguna 1.7.1/1.8.0 menerima checker yang benar.
- Composer Ruang Ngopi tidak lagi menyusut saat keyboard terbuka: navigasi bawah dan header/status/pencarian disembunyikan sementara, chip @semua tetap terlihat, dan kolom ketik minimum dua baris.

## Catatan versi 1.8.0

- Composer Ruang Ngopi: chip **@semua** menonjol + chip mention anggota (sisip di kursor, tanpa duplikat, ketuk lagi untuk menghapus), template tugas Riset/Produksi/Review/Upload, panel status tugas per akun, indikator voice note/call, dan tombol Bangunkan grup.
- Monitor: dashboard Kesehatan Akun (Siap/Menyiapkan/Tidur/Belum login/Renderer mati/Gagal bangun, RAM hangat, peringatan RAM, Bangunkan grup).
- Pengaturan: mode RAM pintar Hemat/Seimbang/Performa + peringatan RAM, backup terenkripsi passphrase (AES-GCM), jadwal backup Harian/Mingguan berupa pengingat saat aplikasi dibuka, restore dengan pratinjau ringkasan sebelum diterapkan, dan diagnostik satu ketuk untuk disalin/dibagikan tanpa data login.
- Splash, logo, dan multi-group Ruang Ngopi dipertahankan.

## Catatan versi 1.7.1

- Perbaikan kritis updater: HTTPS + host GitHub saja, redirect terbatas tanpa downgrade, asset persis sesuai tag, verifikasi ukuran/SHA-256/package/`versionCode`/`versionName`/signer sebelum pemasangan, unduhan bisa dibatalkan, dan cache lama tidak dipasang tanpa verifikasi ulang.
- Workflow rilis fail-closed: tanpa empat signing secrets tidak ada tag/release yang diterbitkan dan tidak ada fallback debug; asset rilis selalu `Warkop Muse <versi> signed.APK` + `.sha256`.
- Tag dan Release dibuat otomatis dari push branch `build-apk`; auto-update aktif setelah Release latest bertanda tangan persisten pertama terbit.

## Struktur proyek

```text
.
├── app/
│   └── src/main/
│       ├── java/com/museai/container/
│       │   ├── MainActivity.kt          # entry point, splash, navigasi
│       │   ├── MuseWebViewManager.kt    # WebView multi-akun, unduhan, upload
│       │   ├── AccountRepository.kt     # data akun dan pengaturan
│       │   ├── LocalSpaceStore.kt       # penyimpanan multi-group Ruang Ngopi lokal
│       │   ├── GroupRoom.kt             # estafet mention antar-akun
│       │   ├── VoiceCallManager.kt      # call push-to-talk dan TTS
│       │   ├── GitHubUpdateManager.kt   # cek/unduh update dari Releases
│       │   └── ui/                      # layar Akun, Monitor, Grup, Pengaturan
│       └── res/                         # logo, splash, tema, ikon
├── .github/workflows/
│   ├── build-apk.yml                    # build APK debug di branch build-apk
│   └── warkop-muse.yml                  # workflow gabungan: debug atau auto tag/release
└── assets/                              # aset promosi
```

## Privasi dan keamanan

- Chat Ruang Ngopi tersimpan lokal di perangkat; tidak ada server ruang bersama pihak ketiga.
- Backup lokal tidak mengekspor password, cookie, token, atau sesi login. Backup terenkripsi dilindungi passphrase yang tidak disimpan aplikasi; laporan diagnostik hanya berisi hitungan status, bukan label akun/nama grup/isi chat.
- Izin kamera/mikrofon WebView hanya untuk origin `muse.ai`.
- Keystore dan password signing tidak disimpan di repo; rilis otomatis memakai GitHub Secrets.
- Aplikasi ini adalah klien WebView tidak resmi untuk muse.ai dan tidak berafiliasi dengan Meta.

## Keterbatasan

- Dikte suara bergantung pada pengenalan suara on-device; di sebagian perangkat Android 11 fitur ini mungkin tidak tersedia dan pengguna perlu mengetik manual.
- Voice note tersimpan dan foreground microphone service belum termasuk; call yang ada bersifat push-to-talk.
- Tidak ada sinkronisasi cloud/multi-perangkat untuk Ruang Ngopi, sesuai prinsip chat lokal tanpa pihak ketiga.
- Isolasi sesi antar-akun bergantung pada dukungan multi-profile WebView perangkat; bila tidak didukung, aplikasi menampilkan peringatan.
- Update di luar Play Store tetap memerlukan persetujuan pemasangan dari pengguna.

## Troubleshooting

**“Aplikasi tidak terinstal” saat update**
Kemungkinan tanda tangan berbeda dari versi terpasang, misalnya berpindah dari build debug lama ke build keystore persisten. Uninstall versi lama sekali, lalu pasang APK rilis terbaru. Pastikan juga file yang dibuka berakhiran `.APK`, bukan ZIP artifact Actions.

**Update tidak ditemukan**
Periksa koneksi internet, lalu cek manual di Pengaturan. Update hanya muncul bila ada GitHub Release latest non-draft/non-prerelease bertanda tangan persisten, tag-nya `v<versi>` lebih baru dari versi terpasang, dan berisi asset `Warkop Muse <versi> signed.APK` atau bentuk ternormalisasi GitHub `Warkop.Muse.<versi>.signed.APK`. Bila aplikasi menampilkan pesan belum ada release, artinya Release signed pertama memang belum diterbitkan dan auto-update belum aktif.

**Halaman akun blank**
Ketuk **Coba Lagi** pada overlay error, atau kembali ke **Beranda** akun. Bila masih blank, tutup dan buka lagi akun tersebut; periksa juga pengaturan hemat RAM (batas WebView hangat dan tidur otomatis) di Pengaturan.

**Muse yang di-tag tidak bangun**
Pastikan akun itu anggota grup aktif dan statusnya bukan “Belum login”. Ketuk chip anggota untuk membangunkan ulang, atau buka akunnya sekali untuk memastikan sesi muse.ai masih aktif. Di jaringan lambat, composer kini ditunggu lebih lama dan dicoba ulang otomatis; pesan kegagalan akan menyebut akun yang belum siap.

**Login tidak tersimpan / akun tercampur**
Pastikan WebView perangkat mendukung multi-profile di halaman Tentang & Diagnostik. Jangan bersihkan data aplikasi; tombol bersihkan cache di Pengaturan tidak menghapus login.

**Unduhan tidak masuk folder Downloads**
Periksa izin penyimpanan/unduhan aplikasi dan ruang bebas perangkat, lalu coba unduh ulang dari akun yang sama.

## Kontribusi

Issue dan pull request diterima di repo ini. Untuk perubahan besar, buka issue dulu agar arahnya jelas. Jangan sertakan keystore, password, token, cookie, atau data pribadi dalam issue, commit, maupun lampiran.

## Asal proyek dan lisensi

Warkop Muse dikembangkan dari fork `Cerminsiji/musemulti` dengan basis upstream [peraja/muse-multi](https://github.com/peraja/muse-multi), dengan perubahan nama, package, UI/UX warkop, chat grup lokal tanpa Cloudflare, dan penguatan privasi.

Lisensi MIT. Lihat [LICENSE](LICENSE).

## Catatan versi 1.8.2

- Composer Ruang Ngopi diperbaiki struktural: saat keyboard terbuka header/pemilih grup/status anggota/pencarian dan navigasi bawah disembunyikan berdasarkan fokus composer dan tinggi layar (deteksi `WindowInsets.ime` saja tidak andal di Android 11 dengan `adjustResize`), kolom ketik terlihat penuh minimum 56dp, chip `@semua`/mention tetap satu baris.
- Tombol **Template tugas** dan **Status tugas** dipindah ke bagian atas layar Ruang Ngopi, tidak lagi di area composer.
