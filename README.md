# L16 (Android)

Aplikasi Android (WebView) untuk Laporan Harian dan Time Sheet & ROB. Seluruh logika ada di
`app/src/main/assets/index.html`; aplikasi bekerja offline.

## Membangun APK di GitHub
1. Unggah **isi** folder ini (bukan folder pembungkusnya) ke root repositori, termasuk folder `.github`.
2. Buka tab **Actions** > workflow **Build APK** (jalan otomatis saat push, atau tekan **Run workflow**).
3. Setelah selesai, unduh APK dari bagian **Artifacts** (`LaporanHarian-debug-apk`).

## Memperbarui tampilan/logika
Ganti `app/src/main/assets/index.html` dengan versi terbaru, lalu push.

## Perilaku di Android
- Excel dan PDF tersimpan otomatis ke `Download/L16/<jenis laporan>` (PDF langsung tanpa dialog cetak).
- History: centang file lalu tekan **Bagikan** untuk mengirim ke WhatsApp, Telegram, email, dll. Hanya file yang diunduh setelah fitur ini ada yang bisa dibagikan.
- History: centang file lalu tekan **Hapus** untuk menghapus hanya file yang dipilih (termasuk salinannya di Download/L16). File yang tidak dicentang tidak ikut terhapus.
- Persyaratan: Android 10 (API 29) atau lebih baru. Build memakai JDK 17, Gradle 8.7, AGP 8.5.2.

## Penandatanganan & pembaruan
- APK ditandatangani dengan kunci tetap `app/l16-release.jks` (alias `l16`, sandi `l16-laporan`), sehingga APK versi berikutnya bisa langsung dipasang di atas yang lama tanpa menghapus data. **Jangan hapus atau ganti file ini**, dan simpan salinannya.
- Setiap rilis baru: naikkan `versionCode` di `app/build.gradle` (12 -> 13, dst.), lalu push.
- ID aplikasi `id.l16.laporanharian2` (nama tetap "L16") berbeda dari versi lama, jadi terpasang berdampingan dengan aplikasi lama.
