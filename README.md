# Warkop Muse

Warkop Muse adalah aplikasi Android multi-akun untuk `https://muse.ai`, dengan identitas visual warkop yang hangat: krem, cokelat kopi, dan hijau tua.

- Package: `com.cerminsiji.warkopmuse`
- Versi: `1.4.9` (`versionCode 17`)
- Minimum Android: 8.0 / API 26
- Setiap akun memakai profil WebView terpisah.
- Meja Grup/Muse Space tersimpan lokal di perangkat. Tidak ada Cloudflare Worker, server ruang bersama, room token, client key, atau endpoint transkripsi pihak ketiga untuk chat grup.
- Estafet grup hanya membangunkan akun yang di-tag melalui WebView `muse.ai` akun tersebut.
- Dikte suara hanya memakai pengenalan suara on-device bila tersedia; bila tidak tersedia, aplikasi meminta pengguna mengetik manual.
- Update checker diarahkan ke repo `Cerminsiji/multimuse`. Bila repo/release belum aktif, pemeriksaan gagal dengan aman dan tidak mengunduh APK dari repo lama.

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
