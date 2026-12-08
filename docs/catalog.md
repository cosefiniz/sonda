# Cihaz kataloğu / Device catalog

Sonda'nın markaya ve modele özel kontrolleri kod değil **veri**dir: `app/src/main/assets/catalog/*.json`.
Bağlanınca telefonun `getprop` parmak izi alınır, eşleşen profillerin kontrolleri tek seferde çalışır ve
her profil raporda tek bir kart olur. Yeni bir marka eklemek için Java bilmek gerekmez.

*Brand- and model-specific checks are data, not code. Add a JSON file to support a new brand.*

## Dosya biçimi / File format

```jsonc
// Yorum satırları (//) serbest.
{
  "id": "xiaomi",                                  // benzersiz kısa ad
  "title": "Xiaomi / Redmi / POCO profili",        // rapordaki kart başlığı
  "match": {                                       // hepsi sağlanmalı; boş {} = her telefon
    "manufacturer": ["xiaomi", "redmi", "poco"],   // ro.product.manufacturer VEYA ro.product.brand
    "brand": ["redmi"],                            // ro.product.brand
    "model_re": "pixel",                           // ro.product.model (regex, büyük/küçük harf duyarsız)
    "sdk_min": 34,                                 // ro.build.version.sdk
    "prop_present": ["ro.mi.os.version.name"]      // bu prop'lardan biri dolu olmalı
  },
  "checks": [
    {
      "id": "rom_region",
      "title": "Yazılım bölgesi",
      "type": "prop",                               // prop | shell | file
      "prop": "ro.product.mod_device",              // type=prop
      // "cmd": "dumpsys battery",                  // type=shell (yalnızca okuma!)
      // "path": "/sys/class/...",                  // type=file
      "extract": "cycle_count:([1-9]\\d*)",         // isteğe bağlı: ilk grup değer olur
      "verified": false,                            // gerçek cihazda denendi mi
      "source": "kaynak URL veya açıklama",
      "rules": [                                    // ilk eşleşen kural kazanır
        {"when": "re:_global", "status": "OK", "note": "{v} — global yazılım."},
        {"when": "any", "status": "INFO", "note": "{v}"}
      ]
    }
  ],
  "tools": [                                        // "Test menüsü" butonunda listelenir
    {"label": "CIT donanım testi", "hint": "…", "activities": ["paket/.Aktivite"], "dial": "*#*#6484#*#*"}
  ]
}
```

### Kurallar / Rules

| `when` | Anlamı |
|---|---|
| `eq:x` / `ne:x` | eşit / eşit değil (büyük-küçük harf duyarsız) |
| `in:a\|b\|c` | listedekilerden biri |
| `re:regex` | regex bulunuyor |
| `lt:n` `le:n` `gt:n` `ge:n` | değerdeki ilk sayıyla karşılaştırma |
| `od:n` | YYYY-AA-GG tarihi bugünden n günden eski |
| `any` | değer boş değil |
| `empty` | değer boş |

`status`: `OK`, `WARN`, `FAIL`, `INFO`. `{v}` notta değerle değiştirilir.

## Güvenlik ilkeleri / Safety rules

1. **Sadece okuma.** Yükleyici, telefonu değiştirebilecek komutları reddeder (`rm`, `settings put`,
   `setprop`, `pm clear/uninstall`, `am start/force-stop`, `input`, `>` yönlendirme, ters tırnak…).
   Uygulama böyle bir katalog dosyasıyla açılmaz.
2. **Yanlış "geçti" yok.** Telefon veriyi vermezse kontrol "okunamadı" sayılır, asla OK olmaz.
3. **Doğrulanmamış kural telefonu düşüremez.** `"verified": false` olan bir kural `FAIL` dese bile
   rapora en fazla `WARN` olarak yansır. Bir kuralı `true` yapmak için gerçek bir cihazda denenmiş
   çıktı örneğini PR'a ekle (IMEI, seri no, hesap gibi kişisel verileri sil).
4. **Uydurma bileşen yok.** `activities` yalnızca cihazda `cmd package resolve-activity` ya da
   `dumpsys package` ile görülmüş adları içerir; emin değilsen sadece `dial` kodu yaz.

## Doğrulama durumu / Verification status

| Profil | Durum |
|---|---|
| Genel Android | FRP durumu, FRP hesap kaydı, açılış nedeni ve yama tarihi Galaxy S24 FE'de (Android 17) doğrulandı. Pil/UFS sysfs, pstore ve takas modu kontrolleri o telefonda okunamadı; başka telefonlarda denenmeli. |
| Samsung | Galaxy S22'de denendi: test menüsü aktivitesi dışarıdan açılamıyor, bu yüzden çevirici yedeği (`*#0#`) kullanılıyor. |
| Xiaomi, OPPO/realme/OnePlus, Honor/Huawei, vivo, Pixel, Motorola | Web araştırmasından; gerçek cihazda **denenmedi**. Katkı bekliyor. |

Pazar araştırması ve kaynaklar: [market.md](market.md).
