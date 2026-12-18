# HudForge

Plugin Paper + web editor untuk membuat HUD kustom (gambar, progress bar, teks) dengan texture bebas dan placeholder (PlaceholderAPI). Cara kerjanya mirip font-image/HUD di ItemsAdder/Oraxen: setiap gambar menjadi glyph di font kustom, posisi diatur dengan "space glyph" bernilai positif/negatif, dan resource pack dibuat otomatis dari library texture.

> **Status:** kode ditulis dan bagian generator resource pack (`PackBuilder`, model HUD, validasi) sudah dites terpisah.
> Plugin **belum pernah dikompilasi dan dijalankan di server Paper** (lingkungan pembuatnya tidak bisa mengakses repo Paper/Maven). Anggap ini versi pertama yang perlu di-build dan dites di server uji dulu. Lihat bagian "Yang perlu dicek" di bawah.

## Build

Butuh JDK 17+ (Gradle wrapper sudah disertakan).

```bash
./gradlew build
# hasil: build/libs/HudForge-1.0.0.jar  -> taruh di plugins/
```

### GitHub

Repo ini sudah berisi workflow GitHub Actions (`.github/workflows/build.yml`):

- Setiap push ke `main` dan pull request: build otomatis, jar tersedia sebagai artifact.
- Push tag berawalan `v` (mis. `git tag v1.0.0 && git push --tags`): build lalu membuat GitHub Release dengan jar terlampir.

Dikompilasi terhadap Paper API 1.20.1, jadi satu jar ditargetkan untuk 1.20.1 sampai versi Paper yang lebih baru. PlaceholderAPI bersifat opsional (soft-depend).

## Mulai cepat

1. Taruh jar di `plugins/`, jalankan server. Plugin membuat `plugins/HudForge/` berisi HUD contoh (`example`), texture contoh, dan token API acak.
2. Edit `config.yml`:
   - `pack.pack-format` **harus** sesuai versi server (lihat <https://minecraft.wiki/w/Pack_format>). Default 34 = 1.21/1.21.1. Untuk versi yang memakai rentang format, isi `pack.min-format` dan `pack.max-format`.
   - Supaya pemain bisa mengunduh pack: isi `rest.public-url` (mis. `https://hud.contoh.com`) atau `pack.url`.
3. `/hud reload`, lalu `/hud editor` di game atau konsol. Buka link yang muncul (token sudah ada di `#token=`).
4. Di editor: unggah PNG (drag and drop), tambah elemen, geser di kanvas, **Save HUD**, lalu **Build & push pack** untuk mengirim pack baru ke pemain online.
5. Agar pemain baru otomatis menerima pack: `pack.send-on-join: true`.

> HUD tampil di **actionbar**. Plugin lain yang mengirim actionbar akan menimpanya sesaat, dan HUD muncul lagi pada siklus render berikutnya.

## Perintah dan permission

| Perintah | Permission | Fungsi |
|---|---|---|
| `/hud toggle` | `hudforge.toggle` (default: semua) | Matikan/nyalakan HUD sendiri (tersimpan) |
| `/hud info` | - | Ringkasan |
| `/hud reload` | `hudforge.admin` | Muat ulang config, HUD, texture, dan bangun ulang pack |
| `/hud pack build` / `pack send [player]` | `hudforge.admin` | Bangun pack / kirim ke pemain |
| `/hud editor` | `hudforge.admin` | Link editor beserta token |
| `/hud token` | `hudforge.admin` | Buat token baru |

## Format file HUD

`plugins/HudForge/huds/<id>.yml` (bisa diedit tangan atau lewat editor):

```yaml
id: main
enabled: true
permission: ""            # kosong = semua pemain
elements:
  - id: health
    type: bar
    x: -91                # 0 = tengah layar, satuan piksel GUI
    y: -14                # piksel di atas baseline actionbar (negatif = lebih bawah)
    layer: 0              # urutan gambar, kecil digambar dulu
    texture: example/health_fill.png
    background: example/bar_empty.png
    steps: 40             # jumlah tahap bar (tiap tahap = 1 glyph di pack)
    value: "%player_health%"
    max: "%player_max_health%"
    direction: left_to_right   # atau right_to_left
    condition: "%player_health% > 0"
  - id: logo
    type: image
    x: 0
    y: 20
    texture: icons/logo.png        # atau: frames: [a.png, b.png] + frame-ticks: 5
  - id: name
    type: text
    text: "<gray>%player_name%"    # MiniMessage + placeholder
    align: center                  # left | center | right
```

- **Texture** bebas: PNG apa pun di `plugins/HudForge/textures/`, subfolder bebas, dirujuk lewat path relatif.
- **condition**: `%a% > 5`, `<`, `>=`, `<=`, `==`, `!=`. Angka dibandingkan sebagai angka, selain itu sebagai teks. Tanpa operator: benar kecuali kosong/`false`/`0`.
- **Placeholder**: dengan PlaceholderAPI terpasang, semua ekspansi PAPI bisa dipakai. Tanpa PAPI tersedia set bawaan kecil: `player_name`, `player_health`, `player_max_health`, `player_food_level`, `player_level`, `player_exp`, `player_remaining_air`, `player_max_air`, `player_world`, `server_online`. Nilai placeholder di elemen teks di-escape agar tidak bisa menyisipkan tag MiniMessage.
- Pack tambahan (font lain, model, dll.) bisa ditaruh di `plugins/HudForge/extra-pack/`. Isinya digabung ke pack hasil build.

## REST API

Semua `/api/*` butuh header `Authorization: Bearer <token>`. `/` (editor) dan `/pack.zip` publik.

| Method | Path | Fungsi |
|---|---|---|
| GET | `/api/status` | Versi, PAPI, jumlah HUD, sha1 pack, peringatan |
| GET | `/api/huds`, `/api/huds/{id}` | Daftar / isi HUD |
| PUT | `/api/huds/{id}` | Simpan HUD (JSON, divalidasi, pack dibangun ulang) |
| DELETE | `/api/huds/{id}` | Hapus HUD |
| GET | `/api/textures` | Daftar texture + ukuran |
| GET/PUT/DELETE | `/api/textures/{path.png}` | Ambil / unggah (body = PNG mentah, maks 1 MiB) / hapus |
| POST | `/api/pack/build?push=true` | Bangun pack; `push=true` mengirim ke pemain online |
| POST | `/api/parse` | `{"player":"Steve","text":"%player_health%"}` |

Keamanan: default hanya `127.0.0.1`. Untuk akses jarak jauh, gunakan SSH tunnel atau reverse proxy HTTPS (`rest.bind` ke `0.0.0.0` lewat HTTP biasa membuat token bisa disadap).

## API untuk plugin buatan sendiri

```java
HudForgeAPI api = HudForgeAPI.get();
api.registerPlaceholder("mana", p -> String.valueOf(manaOf(p)));   // dipakai sebagai %mana% di file HUD
api.setHudVisible(player, false);
String glyph = api.glyph("main", "logo");   // karakter glyph gambar -> font image di chat/title
Component c = Component.text(glyph).font(api.font());
```

Tambahkan `depend: [HudForge]` (atau `softdepend`) di `plugin.yml` plugin Anda dan `compileOnly` jar HudForge.

## Cara kerja singkat

- Tiap gambar/langkah bar menjadi glyph PUA (`U+E100`+) di font `hudforge:hud`. Glyph identik dipakai ulang.
- Posisi X: karakter "space" (±1, 2, 4 ... 1024 px) menggeser kursor. Baris selalu diakhiri dengan lebar bersih 0 sehingga x=0 tepat di tengah layar.
- Posisi Y: nilai `ascent` bitmap provider; gambar dipadding transparan bila perlu karena `ascent` tidak boleh melebihi `height`.
- Lebar teks bawaan dihitung dari tabel lebar font vanilla agar elemen teks bisa rata kiri/tengah/kanan.

## Batasan dan yang perlu dicek

- **Belum diuji di server sungguhan.** Hal yang paling mungkin perlu disetel:
  - `pack.pack-format` salah = pack ditolak/diberi peringatan oleh klien.
  - Jika elemen bergeser ke samping sedikit demi sedikit, ubah `pack.glyph-advance-extra` (vanilla: 1).
  - Beberapa versi lama mungkin tidak menerima `ascent` negatif; jika gambar dengan `y` negatif tidak muncul, naikkan `y` ke ≥ 0 dan geser dengan elemen lain.
- Teks memakai font vanilla, jadi `y` tidak berpengaruh pada elemen teks; lebar karakter non-ASCII hanya perkiraan.
- Satu actionbar per pemain: HUD bersaing dengan plugin lain yang memakai actionbar.
- Pack dikirim lewat `setResourcePack` (satu pack per klien). Untuk menggabungkan dengan pack server lain, taruh isinya di `extra-pack/`.
- Pratinjau editor hanya perkiraan (font teks berbeda, warna MiniMessage tidak ditampilkan).
- Belum mendukung Folia.
