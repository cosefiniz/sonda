# Yol haritası / Roadmap

Sonda bir Samsung Galaxy alışverişi için doğdu. Hedef: **her Android telefonda** çalışan genel bir
ekspertiz, üstüne markaya/modele özel **ek kontrolleri otomatik bulan** bir cihaz kataloğu.

*Sonda started as a Samsung-only checker. The goal is a generic inspection that runs on any Android
phone, plus a device catalog that automatically adds brand- and model-specific checks.*

---

## 1. Mimari: Çekirdek + Katalog / Core + Catalog

```
bağlan ─► Parmak izi (probe) ─► Katalog eşleştirme ─► Çekirdek testler + eşleşen ek testler ─► Analiz ─► Rapor
connect     fingerprint           catalog match          core checks + matched extra checks      analyze    report
```

### 1.1 Cihaz parmak izi / Device fingerprint
Bağlanınca tek seferde toplanır ve sonraki her adımın girdisi olur:

- Üretici / marka / model / cihaz kodu (`ro.product.*`), Android & güvenlik yaması sürümü
- Yonga seti (`ro.soc.*`, `ro.board.platform`), ROM ailesi (One UI, HyperOS/MIUI, ColorOS, OxygenOS, Pixel…)
- Var olan sistem servisleri (`service list`), sistem özellikleri (`pm list features`)
- Var olan sistem paketleri (`pm list packages -s`) — üreticiye özel tanılama uygulamaları için

### 1.2 Yetenek kataloğu / Capability catalog
Kod yerine **veri**: `catalog/` altında, katkıya açık JSON dosyaları.

```jsonc
// catalog/samsung.json (taslak)
{
  "id": "samsung",
  "match": { "manufacturer": ["samsung"] },
  "checks": [
    { "id": "battery.asoc", "cmd": "dumpsys battery", "parse": "samsung_battery" },
    { "id": "kmsg.reset_codes", "cmd": "dumpsys dropbox", "parse": "samsung_kmsg" },
    { "id": "knox.warranty_bit", "prop": "ro.boot.warranty_bit", "bad": ["1"] }
  ],
  "tools": [
    { "id": "hw_test_menu", "label": "Test menüsü", "activity": "com.sec.android.app.hwmoduletest/.HwModuleTest", "fallbackDial": "*#0#" }
  ]
}
```

- Eşleşme kuralları: üretici, model listesi/desen, Android sürümü, var olan servis/paket/özellik.
- Her kontrol bir **çözücüye** (parser) bağlanır; çözücüler Java'da, eşleşme ve komutlar JSON'da.
- **Katalog taraması:** bağlantıdan sonra "Bu cihaz için 7 ek kontrol bulundu" gibi gösterilir;
  eşleşmeyen cihazda yalnızca çekirdek testler çalışır — asla hata vermez.
- Katalog uygulamanın içinde gelir (çevrimdışı çalışır). İleride isteğe bağlı, imzalı güncelleme düşünülebilir.

---

## 2. Aşamalar / Milestones

### v0.3 — Genel çekirdek (tüm Android'ler)
- [ ] `Checks` → `Check` arayüzü + kayıt sistemi; Samsung'a özel kısımları ayır
- [ ] Cihaz parmak izi ekranı (marka, model, ROM, yama tarihi)
- [ ] AOSP genel kontroller:
  - [ ] Bootloader kilidi & verified boot (`ro.boot.verifiedbootstate`, `ro.boot.flash.locked`, `ro.boot.vbmeta.device_state`)
  - [ ] Genel boot reason geçmişi (`sys.boot.reason`, `persist.sys.boot.reason.history`)
  - [ ] Dropbox: `SYSTEM_TOMBSTONE`, `SYSTEM_LAST_KMSG`, `SYSTEM_FSCK`, `system_server_*` (marka bağımsız)
  - [ ] Pil: Android 14+ döngü sayısı ve sağlık alanları (cihaz destekliyorsa)
  - [x] FRP durumu ve "sıfırlanınca kilit çıkar mı" (`dumpsys persistent_data_block`)
  - [x] Güvenlik yaması yaşı uyarısı
  - [x] Android 16+ takas modu (`tradeinmode getstatus`): pil sağlığı, döngü, depolama ömrü — telefon takas modundaysa
- [ ] Desteklenmeyen kontrolü "uygulanamaz" diye göster (yanlış "geçti" yok)

### v0.4 — Katalog + ilk marka profilleri
- [x] `catalog/` JSON formatı, yükleyici ve **salt-okuma doğrulayıcısı** (yazma komutu içeren katalog reddedilir)
- [ ] Doğrulayıcıyı CI'da çalıştır (GitHub Actions)
- [x] Profiller: Genel Android, Samsung, Xiaomi/Redmi/POCO, OPPO/realme/OnePlus, Honor/Huawei, vivo, Pixel, Motorola
- [ ] Her profili **gerçek cihazda doğrula** (şu an sadece Genel + Samsung doğrulandı) — öncelik: [docs/market.md](docs/market.md)
- [ ] Samsung'a özel analizin (Checks/Analyze) bir kısmını kataloğa taşı
- [x] Üretici gizli test menüleri: "Test menüsü" butonu markaya göre listeler
- [x] Profil yazma rehberi: [docs/catalog.md](docs/catalog.md)

### v0.5 — Rapor ve kullanım
- [ ] PDF / paylaşılabilir HTML rapor, telefonun parmak iziyle
- [ ] İngilizce arayüz (çoklu dil)
- [ ] Testler sırasında canlı ilerleme + "en kritik 3 bulgu" özeti
- [ ] Geçmiş: aynı telefonu ikinci kez test edince farkları göster

### Sonrası / Later
- [ ] USB-OTG kablo ile bağlanma (Wi-Fi'sız ortam)
- [ ] Etkileşimli donanım testleri (dokunmatik ızgara, ölü piksel, hoparlör/mikrofon döngüsü) karşı telefonda
- [ ] Ekran / batarya / kamera **orijinal mi** sinyalleri (parça seri numarası eşleşmesi destekleyen cihazlarda)
- [ ] F-Droid yayını

---

## 3. İlkeler / Principles

1. **Sadece okuma.** Karşı telefonda hiçbir şeyi değiştirmeyen testler.
2. **Ağ yok.** Hiçbir veri internete gitmez; katalog uygulamanın içinde.
3. **Yanlış "geçti" yok.** Emin olunamayan kontrol "bilgi" ya da "uygulanamaz" olarak gösterilir.
4. **Her bulgunun yorumu olsun.** Kod değil, ne anlama geldiği ve ne yapılması gerektiği.

## Katkı / Contributing

Elinde farklı marka bir telefon varsa en değerli katkı: bir test çalıştırıp hangi kontrollerin
"uygulanamaz" kaldığını ve o markada aynı bilgiyi veren komutu issue olarak paylaşmak.
Kişisel veri (IMEI, hesap, seri numarası) içeren çıktıları paylaşmadan önce temizle.

*Have a phone from another brand? Run Sonda, report which checks came back "not applicable" and the
command that gives the same information on that brand. Strip personal data (IMEI, accounts, serials) first.*
