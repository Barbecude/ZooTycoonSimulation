# Zoo Tycoon Simulation

![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-62B47A?style=flat-square)
![Fabric Loader](https://img.shields.io/badge/Fabric%20Loader-%3E%3D0.16.10-DBD0B4?style=flat-square)
![Java](https://img.shields.io/badge/Java-21-E76F00?style=flat-square)
![License](https://img.shields.io/badge/License-MIT-3DA639?style=flat-square)

Mod simulasi manajemen kebun binatang untuk Minecraft Java Edition (Fabric 1.21.1). Pemain mengelola lahan, membangun kandang dan fasilitas berbasis skematik melalui NPC Builder, mempekerjakan staf, merawat kesehatan satwa, menyuplai gudang pusat, serta mengoperasikan kendaraan kebun binatang.

---

## Ringkasan Fitur Utama

1. Klaim Lahan dan Zona Manajemen
   - Penandaan area kebun binatang dan pembelian lahan langsung melalui antarmuka manajemen (`Tongkat Manajemen` atau `Right Shift`).
   - Pengelolaan saldo emerald dan riwayat transaksi masuk/keluar kebun binatang.

2. Konstruksi Skematik dan Builder AI
   - Pratinjau penempatan skematik 3D sebelum pembangunan dimulai (`Shift`/`Ctrl`/`Alt` + Scroll).
   - NPC Builder mengambil material dari gudang/peti dan membangun struktur lapis demi lapis secara bertahap dengan blok air dipasang sebagai tahap finishing terakhir.

3. Ekosistem Satwa dan Kaca Pembesar Hologram
   - Pelacakan status lapar, haus, kebersihan, suhu habitat, kesehatan (sakit/sembuh), serta kebutuhan air/makan satwa.
   - Kaca Pembesar (`Magnifying Glass`) menampilkan hologram 3D status satwa secara real-time, lengkap dengan `Watering Can`, `Brush`, serta item uji `Vial Penyakit Satwa` dan `Suntikan Obat Satwa`.
   - Dukungan `Heater` dan `Cooler` untuk menyesuaikan suhu kandang serta kompatibilitas musim/bioma.

4. Staf Kebun Binatang dan Gudang Pusat
   - Zookeeper: memantau satwa, membersihkan satwa, dan mengisi `Feeding Trough` sesuai diet satwa (`AnimalDietRegistry`) dari pasokan pemain atau gudang.
   - Cashier: mengoperasikan loket tiket, kedai makanan/burger, dan kedai minuman dengan manajemen antrean serta stok barang.
   - Security dan Hunter: menjaga kebun binatang dari pemburu liar (`Hunter`) serta menangani situasi darurat.
   - Inspector: mengevaluasi kelayakan kebun binatang dan menerbitkan surat hasil inspeksi (`Inspection Letter`) serta spanduk lisensi Tier 1-5 (`License Banner`).
   - Empty Barrel Warehouse: gudang pusat yang menampung suplai bahan konstruksi, pakan satwa, dan stok kedai staf.

5. Pengunjung, Kepuasan, dan Fasilitas
   - Pengunjung memiliki profil mood dinamis (senang, lapar, haus, antre toilet, takut, hingga kesal saat stok kedai habis atau kasir bermasalah) disertai komentar alami.
   - Fasilitas pendukung berupa `Toilet`, `Trash Can`, `Gacha Machine`, serta papan informasi satwa (`Animal Info Board`).

6. Kendaraan Kebun Binatang
   - Beragam kendaraan kustom (`Jeep CJ-5`, `Buhanka`, `Ecto-1A`, `Truk 1`, `Truk 2`, `NEFAZ-66052`, `Vanna`, `Armored Truck 4x4`, `ZAZ-968A/M`, dan lainnya) dengan lampu utama malam hari, suara mesin, bagasi angkut satwa, serta kamera mengekor yang otomatis mengikuti belokan dan kembali sejajar saat melaju maju.

---

## Kontrol dan Shortcut Utama

| Konteks | Input | Fungsi |
|---|---|---|
| Umum | Right Shift | Membuka menu utama Zoo Management |
| Umum | Stick + Scroll (Shift / Ctrl / Alt) | Memutar atau menggeser posisi pratinjau skematik dan batas klaim |
| Kendaraan | W / A / S / D dan Space | Menjalankan, membelokkan, memundurkan, dan mengerem kendaraan |
| Kendaraan | G | Memuat satwa terdekat ke bagasi kendaraan |
| Kendaraan | H | Menyalakan atau mematikan lampu utama kendaraan |
| Kendaraan | Ctrl + Scroll (Third Person Back) | Mengatur jarak kamera kendaraan |
| Kendaraan | Mouse | Menggerakkan kamera bebas dan kembali otomatis saat melaju maju |

---

## Perintah Penting (Commands)

- `/zootycoon start` : Memulai atau mereset skenario simulasi kebun binatang.
- `/zootycoon carecenter set` : Menetapkan area pusat perawatan satwa sakit.
- `/zootycoon surat` : Menerbitkan ulang surat inspeksi kebun binatang.
- `/zootycoon lapar|haus|toilet|takut [jumlah]` : Menguji spawn pengunjung dengan mood tertentu.
- `/satwa <lapar|haus|bersih|darah|sakit|sembuh>` : Mengatur atau memantau status satwa target.
- `/emerald <jumlah>` : Mengatur saldo emerald kebun binatang.

---

## Panduan Pengembang

### Kebutuhan Lingkungan
- Java Development Kit 21
- Gradle Wrapper (`gradlew` / `gradlew.bat`)
- Minecraft `1.21.1`, Fabric Loader `0.16.10`, Fabric API `0.116.0+1.21.1`

### Build dan Pengujian

```powershell
# Menjalankan seluruh unit test
.\gradlew.bat test --no-daemon

# Build penuh dan menyalin jar mod ke profil Modrinth (copyToModrinth)
.\gradlew.bat build --no-daemon
```

Setelah `build` selesai, berkas `zootycoon-1.0.0.jar` dihasilkan di `build/libs/` dan disalin otomatis oleh task Gradle `copyToModrinth`.

### Struktur Direktori Utama

```text
zooTycoonSimulation/
├── docs/                           Peta masterplan dan dokumentasi visual
├── src/
│   ├── main/java/net/zootycoon/    Logika inti, entitas, UI, renderer, jaringan, dan mixin
│   ├── main/resources/assets/      Model, tekstur, suara, dan berkas bahasa (id_id, en_us)
│   ├── main/resources/data/        Advancement, resep, loot table, dan tag datapack mod
│   └── test/java/net/zootycoon/    Suite unit test dan regresi (Tier 1 - Tier 4)
├── build.gradle                    Konfigurasi Fabric Loom 1.7.4 dan task build
└── gradle.properties               Versi Minecraft, Fabric Loader, dan metadata mod
```

---

## Lisensi

Proyek ini dirilis di bawah lisensi MIT. Lihat [LICENSE.txt](LICENSE.txt) untuk detail lengkap.
