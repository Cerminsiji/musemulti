# Warkop Muse

Warkop Muse adalah aplikasi Android multi-akun untuk `https://muse.ai`, dengan identitas visual warkop yang hangat: krem, cokelat kopi, dan hijau tua, dengan logo para Muse ngopi bareng, splash screen, dan animasi loading Muse ngopi.

- Package: `com.cerminsiji.warkopmuse`
- Versi: `1.5.0` (`versionCode 18`)
- Minimum Android: 8.0 / API 26
- Setiap akun memakai profil WebView terpisah.
- Meja Grup/Muse Space tersimpan lokal di perangkat. Tidak ada Cloudflare Worker, server ruang bersama, room token, client key, atau endpoint transkripsi pihak ketiga untuk chat grup.
- Estafet grup hanya membangunkan akun yang di-tag melalui WebView `muse.ai` akun tersebut.
- Dikte suara hanya memakai pengenalan suara on-device bila tersedia; bila tidak tersedia, aplikasi meminta pengguna mengetik manual.
- Update checker memakai GitHub Releases repo `Cerminsiji/musemulti`; source/build berada di branch `build-apk` (https://github.com/Cerminsiji/musemulti/tree/build-apk).

## Build

Prasyarat: JDK 17 dan Android SDK 34.

```bash
./gradlew assembleDebug
```

APK debug berada di `app/build/outputs/apk/debug/app-debug.apk`.

## Asal proyek

Warkop Muse dikembangkan dari fork `Cerminsiji/musemulti` (basis `peraja/muse-multi`) dengan perubahan nama, package, UI/UX, dan penguatan privasi chat grup lokal.

## Lisensi

MIT. Lihat [LICENSE](LICENSE).


## Nama room

Nama room/Meja Grup bisa diganti sendiri dari ikon pensil atau dengan mengetuk judul room di tab grup. Nama tersimpan lokal di perangkat, maksimal 40 karakter, bisa direset ke “Meja Grup Muse”, dan mengganti nama tidak mengubah riwayat pesan.
