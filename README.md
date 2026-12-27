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

## Auto-release

Workflow `.github/workflows/release-warkop-muse.yml` berjalan saat tag `v*` dipush atau lewat **workflow_dispatch** dengan input tag. Tag harus cocok dengan `versionName` di `app/build.gradle.kts` (mis. `versionName 1.5.0` → tag `v1.5.0`). Workflow membuat GitHub Release non-draft/non-prerelease/latest dengan APK `warkop-muse-<version>.apk`, sehingga endpoint `releases/latest` yang dibaca update checker menemukan file `.apk`.

Untuk update Android yang bisa menimpa instalasi lama, package harus sama, `versionCode` harus naik, dan signing key harus sama. Atur GitHub Secrets berikut di **Settings → Secrets and variables → Actions** (jangan commit keystore/password ke repo):

- `WARKOP_KEYSTORE_BASE64`
- `WARKOP_KEYSTORE_PASSWORD`
- `WARKOP_KEY_ALIAS`
- `WARKOP_KEY_PASSWORD`

Tanpa secrets itu workflow fallback ke APK debug. Debug key di runner GitHub bisa berubah, jadi APK debug hasil auto-release mungkin tidak bisa menimpa APK Warkop Muse yang sudah terpasang.
