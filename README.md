<p align="center"><img src="docs/logo.svg" width="112" alt="Sonda logo"></p>

<h1 align="center">Sonda</h1>
<p align="center"><b>2. el telefon ekspertizi — kablosuz ADB ile, tek telefondan.</b><br>
<i>Second-hand phone inspection over wireless ADB, from your own phone.</i></p>

<p align="center">
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/badge/license-Apache--2.0-blue"></a>
  <img alt="Android" src="https://img.shields.io/badge/Android-11%2B-3DDC84">
  <img alt="Status" src="https://img.shields.io/badge/status-beta-orange">
</p>

[Türkçe](#türkçe) · [English](#english)

---

## Türkçe

İkinci el telefon alırken satıcının yanında 10 dakikan var. Sonda, **kendi telefonundan** karşı telefona
kablosuz hata ayıklama (wireless ADB) ile bağlanır, telefonun kendi kayıtlarını okur ve sana
**anlaşılır bir rapor** verir: geçti / dikkat / sorunlu, her maddenin altında kısa bir yorumla.

<p align="center"><img src="docs/screenshot-connect.png" width="300" alt="Bağlantı ekranı"></p>

### Neye bakar?

| Alan | Ne arar |
|---|---|
| **Çökme / panik geçmişi** | Kernel panic, watchdog, beklenmedik yeniden başlama, dosya sistemi bozulması, okuma (SIGBUS) hataları — depolama çipi ya da anakart arızasının izleri |
| **Yeniden başlama kayıtları** | Boot reason geçmişi, zorla kapanmalar (hard reset), SMPL |
| **Pil** | Sağlık (ASoC), döngü sayısı, maksimum sıcaklık, **pil değişmiş mi** (üretim / ilk kullanım tarihleri) |
| **Root / bootloader / Knox** | Warranty bit, verified boot, root izleri |
| **Hesaplar / FRP / MDM** | Google & Samsung hesabı, KnoxGuard, şirket (MDM) kilidi |
| **Depolama** | Doluluk, yazma hızı, gecikme |
| **Donanım** | Ekran (yenileme hızı), kameralar, parmak izi, sensörler, sıcaklık, şebeke |
| **IMEI** | Tek tıkla IMEI'yi okur, panoya kopyalar ve e-Devlet IMEI sorgulamayı açar |

Ayrıca karşı telefonda titreşim, donanım test menüsü (`*#0#`) ve Samsung Members tanılamayı tek tuşla açar.

**Cihaz kataloğu:** Bağlanınca telefonun markası/modeli tanınır ve [katalogdan](docs/catalog.md) ona uygun
ek kontroller (FRP durumu, açılış nedeni, yama yaşı, pil/depolama ömrü…) ve gizli test menüleri
(Samsung `*#0#`, Xiaomi CIT, Pixel Diagnostics, Motorola CQA…) otomatik eklenir.

> **Şu an** Sonda Samsung Galaxy için yazıldı ve yalnızca Samsung telefonlarda (Galaxy S22 ve S24 FE) denendi.
> Kontrollerin bir kısmı genel Android verisi okur, ama diğer markalarda henüz test edilmedi.
> Tüm markalar ve cihaz kataloğu için plan: [ROADMAP.md](ROADMAP.md).

### Nasıl kullanılır?

1. Sonda'yı kendi telefonuna kur (Android 11+).
2. Test edilecek telefonu senin hotspot'una ya da aynı Wi-Fi'a bağla.
3. Onda: **Geliştirici seçenekleri → Kablosuz hata ayıklama → Eşleme kodu ile cihaz eşle**.
4. Sonda'ya 6 haneli kodu yaz. Adres otomatik bulunur, testler kendiliğinden başlar.
5. İş bitince karşı telefonda kablosuz hata ayıklamayı kapat.

### Gizlilik ve güvenlik

- Sonda **hiçbir veriyi internete göndermez**. `INTERNET` izni yalnızca yerel ağdaki ADB bağlantısı içindir.
  (IMEI butonu e-Devlet sayfasını tarayıcında açar; IMEI'yi oraya sen yapıştırırsın.)
- Rapor sadece sen "Paylaş/Kopyala" dersen telefonundan çıkar.
- ADB eşleştirme anahtarı yalnızca senin telefonunda saklanır; yedeğe ve cihaz taşımaya dahil edilmez.
- Testler karşı telefonda **sadece okuma** yapar; ayar değiştirmez, dosya silmez. Hızlı araçlar
  (titreşim, test menüsü, tanılama) yalnızca sen basınca karşıda bir ekran açar.
- Bir güvenlik açığı bulursan: [SECURITY.md](SECURITY.md).

### Derleme

JDK 17+ ve Android SDK gerekir.

```powershell
$env:ANDROID_HOME = "C:\path\to\android-sdk"   # ya da local.properties içinde sdk.dir
.\gradlew.bat assembleDebug                     # macOS/Linux: ./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

### Uyarı

Sonda bir ön kontrol aracıdır; sonuçlar telefonun kendi kayıtlarına dayanır ve kesin teşhis değildir.
Silinmiş ya da sahte kayıtları göremez. Satın alma kararını yine de fiziksel kontrolle birlikte ver.
Sonda hiçbir telefon üreticisiyle bağlantılı değildir.

---

## English

Buying a used phone and only have ten minutes with the seller? Sonda connects from **your own phone** to
theirs over wireless debugging, reads the phone's own logs and gives you a **plain-language report**:
pass / warn / fail, each with a short explanation.

### What it checks

- **Crash & panic history**: kernel panics, watchdog resets, unexpected reboots, file-system
  corruption, SIGBUS read errors (signs of a failing storage chip or mainboard)
- **Reboot history**: boot reasons, hard resets, SMPL
- **Battery**: health, cycle count, max temperature, whether the battery was **replaced**
- **Root / bootloader / Knox**: warranty bit, verified boot, root traces
- **Accounts / FRP / MDM**: Google & Samsung accounts, KnoxGuard, enterprise locks
- **Storage**: usage, write speed, latency
- **Hardware**: display refresh rate, cameras, fingerprint, sensors, thermals, cellular
- **IMEI**: reads it, copies it, and opens Turkey's official e-Devlet IMEI lookup

Sonda was written for Samsung Galaxy and has only been tested on Samsung phones so far. Some checks
read generic Android data but are untested on other brands. See [ROADMAP.md](ROADMAP.md) for
multi-brand support and the device capability catalog.

### Usage

1. Install Sonda on your phone (Android 11+).
2. Put the phone under test on your hotspot or the same Wi-Fi.
3. On it: **Developer options → Wireless debugging → Pair device with pairing code**.
4. Type the 6-digit code into Sonda. The address is discovered automatically and the tests start.
5. Turn wireless debugging off on the other phone when you are done.

### Privacy & security

Sonda sends nothing to the internet; the `INTERNET` permission is only for the local ADB socket
(the IMEI button opens the e-Devlet page in your browser, where you paste it yourself).
Reports leave your phone only when you share them. The ADB pairing key stays on your device and is
excluded from backups. The target phone is only read, never modified. See [SECURITY.md](SECURITY.md).

### Build

JDK 17+ and the Android SDK are required: `./gradlew assembleDebug`.

### License

[Apache-2.0](LICENSE). Third-party notices: [NOTICE](NOTICE).
