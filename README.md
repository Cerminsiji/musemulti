<div align="center">

<img src="app/src/main/res/drawable-nodpi/ic_muse_mascots.png" alt="Logo para Muse ngopi bareng di Warkop Muse" width="160">

# Warkop Muse

**Ngopi bareng, kerja bareng.**

Aplikasi Android multi-akun untuk [muse.ai](https://muse.ai) dengan identitas visual warkop yang hangat: krem, cokelat kopi, karamel, dan hijau tua.

[![Versi](https://img.shields.io/badge/versi-1.6.1-brown)](https://github.com/Cerminsiji/musemulti/tree/build-apk)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-green)](#cara-instal)
[![Lisensi](https://img.shields.io/badge/lisensi-MIT-blue)](LICENSE)

[Unduh dari Releases](https://github.com/Cerminsiji/musemulti/releases) ·
[Source branch `build-apk`](https://github.com/Cerminsiji/musemulti/tree/build-apk)

</div>

| | |
|---|---|
| Package | `com.cerminsiji.warkopmuse` |
| Versi | `1.6.1` (`versionCode 21`) |
| Android minimum | 8.0 / API 26 |
| Target SDK | 34 |
| Nama file APK rilis | `Warkop Muse 1.6.1 signed.APK` |

## Tentang

Warkop Muse menjalankan beberapa akun Muse dalam satu aplikasi Android. Setiap akun memakai profil WebView terpisah, sehingga sesi login antar-akun tidak tercampur selama WebView perangkat mendukung multi-profile.

Fitur grupnya bernama **Meja Grup**: ruang lokal untuk memberi tugas ke akun Muse tertentu dengan mention. Pesan grup disimpan di perangkat sendiri, bukan di server bersama.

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

### Meja Grup lokal tanpa pihak ketiga

- Pesan grup disimpan lokal di perangkat sebagai JSON privat aplikasi, maksimum 500 pesan.
- **Tidak ada Cloudflare Worker, server ruang bersama, room token, client key, atau endpoint transkripsi pihak ketiga** untuk chat grup.
- Hanya akun yang di-tag, `@semua`, atau peserta call yang dibangunkan; akun lain tetap tidur untuk menghemat RAM.
- Estafet tugas hanya melalui WebView `muse.ai` milik akun yang di-tag.
- Nama room bisa diganti sendiri: buka **Meja Grup**, ketuk ikon pensil atau judul room, isi nama baru (maksimal 40 karakter), lalu **Simpan**. Tombol **Reset** mengembalikan nama ke “Meja Grup Muse”. Nama tersimpan lokal dan mengganti nama tidak mengubah riwayat pesan.
- Pencarian pesan/pengirim/mention, salin pesan, hapus pesan, ekspor riwayat sebagai file `.txt`, dan konfirmasi sebelum membersihkan seluruh riwayat.
- Notifikasi lokal saat balasan Meja Grup selesai dan pengguna tidak sedang melihat grup. Tanpa server push pihak ketiga.
- Call push-to-talk dengan TTS lokal. Dikte suara hanya memakai pengenalan suara on-device bila tersedia; bila tidak tersedia, aplikasi meminta pengguna mengetik manual.

### Tampilan dan kenyamanan

- Logo para Muse ngopi bareng di warkop, splash screen “Ngopi bareng, kerja bareng”, dan animasi loading Muse ngopi.
- Tema **Sistem / Terang / Gelap** dengan palet warkop.
- Navigasi bawah selalu berlabel: **Akun, Monitor, Meja Grup, Pengaturan**.

### Backup, hemat RAM, dan update

- Backup/impor lokal (JSON) untuk konfigurasi akun, pengaturan, nama room, dan riwayat Meja Grup. Backup **tidak** berisi password, cookie, token, atau file avatar.
- Pengaturan hemat RAM: batas 1–4 WebView hangat, tidur otomatis 15 detik–5 menit, dan bersihkan cache WebView tanpa menghapus login.
- Update checker membaca GitHub Releases repo ini; cek otomatis saat aplikasi dibuka bisa dimatikan, tombol cek manual tetap tersedia, dan changelog rilis ditampilkan di Pengaturan.
- Halaman **Tentang & Diagnostik**: versi, package, potongan signer SHA-256, versi WebView, dukungan multi-profile, ruang bebas, dan tombol salin laporan tanpa data sensitif.

## Cara instal

1. Unduh file APK dari [Releases](https://github.com/Cerminsiji/musemulti/releases). Nama file rilis mengikuti format `Warkop Muse <versi> signed.APK`, contohnya `Warkop Muse 1.6.1 signed.APK`.
2. Buka file `.APK` tersebut di HP Android 8.0 atau lebih baru.
3. Bila diminta, izinkan **“Pasang aplikasi tidak dikenal”** untuk aplikasi yang membuka file APK (mis. File Manager atau browser).
4. Ketuk **Pasang**, lalu buka Warkop Muse dan tambahkan akun Muse pertamamu.

Catatan: artifact di tab **Actions** GitHub berbentuk ZIP dan bukan file instalasi langsung. Untuk instalasi, gunakan file `.APK` dari **Releases**.

### Transisi tanda tangan (signing)

Versi debug awal (1.4.9/1.5.0) ditandatangani debug key runner GitHub yang bisa berubah tiap build. Mulai 1.5.1, APK ditandatangani **keystore persisten** yang sama untuk rilis berikutnya.

Karena tanda tangannya berbeda, APK 1.5.1/1.6.0/1.6.1 **tidak bisa menimpa** instalasi debug lama. Uninstall Warkop Muse versi debug lama sekali, lalu pasang versi bertanda tangan persisten. Data lokal aplikasi lama bisa hilang saat uninstall. Setelah itu, update berikutnya dengan keystore yang sama dan `versionCode` lebih tinggi bisa menimpa normal, termasuk lewat auto-update.

## Update dan auto-update

Aplikasi memeriksa rilis terbaru di [GitHub Releases Cerminsiji/musemulti](https://github.com/Cerminsiji/musemulti/releases). Bila ada versi lebih baru, aplikasi menawarkan unduhan APK rilis tersebut; pemasangan tetap memerlukan persetujuan pengguna di Android.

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

Workflow [`.github/workflows/release-warkop-muse.yml`](.github/workflows/release-warkop-muse.yml) berjalan saat tag `v*` dipush, atau manual lewat **workflow_dispatch** dengan input tag.

Urutan rilis versi berikutnya:

1. Naikkan `versionName` dan `versionCode` di `app/build.gradle.kts`, lalu push ke branch `build-apk`.
2. Pastikan empat GitHub Secrets signing sudah terpasang (lihat di bawah).
3. Buat tag yang cocok dengan `versionName`, misalnya `versionName 1.6.1` → tag `v1.6.1`, dari commit terbaru branch `build-apk`.
4. Workflow membangun APK, menamainya `Warkop Muse <versi> signed.APK` beserta file `.sha256`, lalu membuat GitHub Release non-draft/non-prerelease/latest.
5. Update checker di aplikasi membaca release latest tersebut dan menemukan file `.APK`.

GitHub Secrets yang dibutuhkan di **Settings → Secrets and variables → Actions** (nama saja; jangan pernah commit nilai secret, keystore, atau password ke repo):

- `WARKOP_KEYSTORE_BASE64`
- `WARKOP_KEYSTORE_PASSWORD`
- `WARKOP_KEY_ALIAS`
- `WARKOP_KEY_PASSWORD`

Tanpa secrets lengkap, workflow fallback ke APK debug dan memberi peringatan. Debug key runner bisa berubah, jadi APK fallback mungkin tidak bisa menimpa instalasi Warkop Muse yang sudah ada.

## Struktur proyek

```text
.
├── app/
│   └── src/main/
│       ├── java/com/museai/container/
│       │   ├── MainActivity.kt          # entry point, splash, navigasi
│       │   ├── MuseWebViewManager.kt    # WebView multi-akun, unduhan, upload
│       │   ├── AccountRepository.kt     # data akun dan pengaturan
│       │   ├── LocalSpaceStore.kt       # penyimpanan Meja Grup lokal
│       │   ├── GroupRoom.kt             # estafet mention antar-akun
│       │   ├── VoiceCallManager.kt      # call push-to-talk dan TTS
│       │   ├── GitHubUpdateManager.kt   # cek/unduh update dari Releases
│       │   └── ui/                      # layar Akun, Monitor, Meja Grup, Pengaturan
│       └── res/                         # logo, splash, tema, ikon
├── .github/workflows/
│   ├── build-apk.yml                    # build APK debug di branch build-apk
│   └── release-warkop-muse.yml          # auto-release saat tag v*
└── assets/                              # aset promosi
```

## Privasi dan keamanan

- Chat Meja Grup tersimpan lokal di perangkat; tidak ada server ruang bersama pihak ketiga.
- Backup lokal tidak mengekspor password, cookie, token, atau sesi login.
- Izin kamera/mikrofon WebView hanya untuk origin `muse.ai`.
- Keystore dan password signing tidak disimpan di repo; rilis otomatis memakai GitHub Secrets.
- Aplikasi ini adalah klien WebView tidak resmi untuk muse.ai dan tidak berafiliasi dengan Meta.

## Keterbatasan

- Dikte suara bergantung pada pengenalan suara on-device; di sebagian perangkat Android 11 fitur ini mungkin tidak tersedia dan pengguna perlu mengetik manual.
- Voice note tersimpan dan foreground microphone service belum termasuk; call yang ada bersifat push-to-talk.
- Tidak ada sinkronisasi cloud/multi-perangkat untuk Meja Grup, sesuai prinsip chat lokal tanpa pihak ketiga.
- Isolasi sesi antar-akun bergantung pada dukungan multi-profile WebView perangkat; bila tidak didukung, aplikasi menampilkan peringatan.
- Update di luar Play Store tetap memerlukan persetujuan pemasangan dari pengguna.

## Troubleshooting

**“Aplikasi tidak terinstal” saat update**
Kemungkinan tanda tangan berbeda dari versi terpasang, misalnya berpindah dari build debug lama ke build keystore persisten. Uninstall versi lama sekali, lalu pasang APK rilis terbaru. Pastikan juga file yang dibuka berakhiran `.APK`, bukan ZIP artifact Actions.

**Update tidak ditemukan**
Periksa koneksi internet, lalu cek manual di Pengaturan. Update hanya muncul bila ada GitHub Release latest non-draft/non-prerelease dengan tag lebih baru dari versi terpasang dan berisi file `.APK`.

**Halaman akun blank**
Ketuk **Coba Lagi** pada overlay error, atau kembali ke **Beranda** akun. Bila masih blank, tutup dan buka lagi akun tersebut; periksa juga pengaturan hemat RAM (batas WebView hangat dan tidur otomatis) di Pengaturan.

**Login tidak tersimpan / akun tercampur**
Pastikan WebView perangkat mendukung multi-profile di halaman Tentang & Diagnostik. Jangan bersihkan data aplikasi; tombol bersihkan cache di Pengaturan tidak menghapus login.

**Unduhan tidak masuk folder Downloads**
Periksa izin penyimpanan/unduhan aplikasi dan ruang bebas perangkat, lalu coba unduh ulang dari akun yang sama.

## Kontribusi

Issue dan pull request diterima di repo ini. Untuk perubahan besar, buka issue dulu agar arahnya jelas. Jangan sertakan keystore, password, token, cookie, atau data pribadi dalam issue, commit, maupun lampiran.

## Asal proyek dan lisensi

Warkop Muse dikembangkan dari fork `Cerminsiji/musemulti` dengan basis upstream [peraja/muse-multi](https://github.com/peraja/muse-multi), dengan perubahan nama, package, UI/UX warkop, chat grup lokal tanpa Cloudflare, dan penguatan privasi.

Lisensi MIT. Lihat [LICENSE](LICENSE).
