# bWAnyak

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png" width="128">

Aplikasi Android untuk membuka **banyak akun WhatsApp (sampai 10)** sekaligus sebagai *perangkat tertaut* (linked devices), dirancang supaya **hemat RAM**.

## Cara kerja

Setiap akun adalah WhatsApp Web resmi (`web.whatsapp.com`) di dalam WebView, dengan **profil WebView terpisah** (cookie, IndexedDB, service worker sendiri). Aplikasi tidak mengubah atau meniru protokol WhatsApp.

## Kenapa hemat RAM

| Teknik | Efek |
|---|---|
| Semua akun berbagi **satu proses renderer** WebView (dipisah lewat Profile, bukan 1 browser/proses per akun) | Tidak ada overhead browser ganda per akun |
| Hanya **N akun aktif** bersamaan (default otomatis sesuai RAM HP: 1-3) | RAM tetap terbatas walau ada 10 akun |
| Akun lain **tidur**: WebView dihancurkan, login tetap tersimpan | Akun tidur ≈ 0 MB, dibuka lagi tanpa scan QR |
| LRU: akun paling lama tidak dibuka ditidurkan duluan | Akun yang sering dipakai tetap siap |
| `onTrimMemory`: saat RAM sistem menipis, akun tak terlihat langsung ditidurkan | Mencegah HP lag / aplikasi di-kill |
| Akun tersembunyi di-`onPause()` + prioritas renderer diturunkan | Tidak ada render/animasi untuk tab yang tidak terlihat |
| Renderer crash (OOM) ditangani, bukan bikin aplikasi crash | Akun dimuat ulang otomatis |
| Opsi "super hemat": bekukan semua JavaScript saat aplikasi ditutup | Hampir 0 CPU di latar belakang (tanpa notifikasi) |
| Opsi matikan gambar otomatis | Hemat RAM & data |
| **Tidur otomatis**: akun yang tidak dibuka 15 menit (bisa diatur) langsung ditidurkan | RAM kembali turun sendiri |
| **Mode ringan**: animasi, transisi & efek blur WhatsApp Web dimatikan | CPU/GPU lebih ringan, terasa lebih gesit |
| Tanpa AppCompat/Material Components (UI bawaan Android saja) | APK & RAM aplikasi lebih kecil |

Perkiraan: 1 akun aktif ≈ 150-300 MB. Dengan batas 2 aktif, 10 akun tetap ≈ 300-600 MB.

**Tradeoff:** akun yang tidur tidak menerima notifikasi. Akun penting bisa di-**pin** (tekan lama tab) supaya selalu aktif.

## Fitur

- Tab akun di atas dengan jumlah pesan belum dibaca, ikon 💤 untuk akun tidur
- Tekan lama tab: ganti nama, pin, tidurkan, muat ulang, hapus
- Notifikasi Android per akun (dari WhatsApp Web)
- Kirim file/foto, rekam voice note
- Menu **Kritik, Masukan dan Saran**: membuka WhatsApp di HP dengan pesan terisi ke pengembang
- Foreground service ringan agar akun aktif tetap tersambung di latar belakang

## Cara pakai (pengguna baru)

1. Unduh [BWAnyak.apk](https://github.com/yogazeminicho/bwanyak/releases/download/latest/BWAnyak.apk), buka, izinkan "instal dari sumber tidak dikenal" kalau diminta, lalu pasang.
2. Buka aplikasi, izinkan notifikasi. Tutorial singkat muncul otomatis (bisa dibuka lagi di menu ⋮ > Cara pakai).
3. Ketuk **+**, beri nama akun, lalu tautkan (lihat bagian di bawah).
4. Ketuk nama akun di atas untuk berpindah. 💤 = akun tidur (hemat RAM). Tekan lama nama akun untuk pin/ganti nama/hapus.
5. Untuk akun yang notifikasinya harus selalu masuk, **pin** akun itu.

## Menautkan akun

Di HP yang punya akun WA: **WhatsApp > Perangkat tertaut > Tautkan perangkat**, lalu scan QR.
Kalau akun WA-nya ada di HP yang sama (tidak bisa scan layar sendiri), di layar login pilih **"Tautkan dengan nomor telepon"** lalu masukkan kode 8 karakter di WhatsApp.

## Syarat

- Android 8.0+
- **Android System WebView / Chrome versi baru** (fitur multi-profil). Kalau versi lama, aplikasi hanya bisa 1 akun dan akan meminta update.

## Build

```
./gradlew assembleRelease
```
APK ada di `app/build/outputs/apk/release/`. GitHub Actions otomatis build APK di setiap push ke `main` dan menaruhnya di Release **latest** (`BWAnyak.apk`).

## Keterbatasan

- Download file dari chat (blob) belum didukung, untuk melihat media gunakan di dalam aplikasi.
- Panggilan suara/video tidak didukung WhatsApp Web di browser ini.
- Tidak berafiliasi dengan WhatsApp/Meta. Pakai secara wajar: spam/otomasi bisa membuat nomor diblokir.
