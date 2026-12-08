package app.telefontest;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.*;

import app.telefontest.Checks.Result;
import app.telefontest.Checks.Shell;
import app.telefontest.Checks.St;

/**
 * Turns each check's raw output into a short plain-language verdict ("Yorum"), and for crash/panic
 * history digs into the stored logs to explain what actually went wrong.
 */
public class Analyze {
    // facts collected while the checks run (model check runs first)
    static String model = "";

    public static void apply(int i, Result r, Shell sh) {
        try {
            switch (i) {
                case 0: model(r); break;
                case 1: root(r); break;
                case 2: battery(r); break;
                case 3: dropbox(r, sh); break;
                case 4: boot(r); break;
                case 5: crashLog(r); break;
                case 6: r.note = r.st == St.OK ? "Hesap yok, sıfırlama sonrası FRP kilidi riski yok."
                        : "Google/Samsung hesabı açıkken telefon sıfırlanırsa FRP kilidine girer ve satıcının şifresi olmadan açılamaz. "
                        + "Satıcı hesaplardan çıkış yapsın, sonra sıfırlasın; kurulumda kendi hesabını ekleyebiliyorsan sorun yok."; break;
                case 7: mdm(r); break;
                case 8: display(r); break;
                case 9: r.note = r.st == St.WARN ? "Kamera modülünün yazılımı telefonun beklediğiyle uyuşmuyor. Bu genelde yan sanayi ya da "
                        + "başka modelden takılmış kamera demek. Fotoğraf/odak/zoom'u mutlaka dene."
                        : "Tüm kamera modülleri telefonla uyumlu görünüyor (değişim izi yok)."; break;
                case 10: r.note = biometricNote(r); break;
                case 11: sensors(r); break;
                case 12: storage(r); break;
                case 13: thermal(r); break;
                case 14: radio(r); break;
            }
        } catch (Throwable t) {
            if (Checks.empty(r.note)) r.note = "Analiz yapılamadı: " + t.getMessage();
        }
    }

    // --------------------------------------------------------------------------------- helpers
    static String v(String text, String regex) { return Checks.val(text, regex); }

    static Calendar ymd(String s) {
        try { Calendar c = Calendar.getInstance(); c.setTime(new SimpleDateFormat("yyyyMMdd", Locale.ROOT).parse(s)); return c; }
        catch (Exception e) { return null; }
    }

    static int monthsBetween(Calendar a, Calendar b) {
        return (b.get(Calendar.YEAR) - a.get(Calendar.YEAR)) * 12 + b.get(Calendar.MONTH) - a.get(Calendar.MONTH);
    }

    /** Approximate launch month (yyyyMM01) of common models. */
    static String release(String m) {
        String[][] t = {{"SM-S90", "20220201"}, {"SM-S91", "20230201"}, {"SM-S711", "20231001"}, {"SM-S92", "20240101"},
                {"SM-S721", "20241001"}, {"SM-S93", "20250201"}, {"SM-G99", "20210101"}, {"SM-G990", "20220101"}};
        String best = null;
        for (String[] r : t) if (m.startsWith(r[0])) best = r[1];
        return best;
    }

    static void worse(Result r, St s) {
        if (rank(s) < rank(r.st)) r.st = s;
    }

    static int rank(St s) { switch (s) { case FAIL: return 0; case WARN: return 1; case OK: return 2; case INFO: return 3; default: return 4; } }

    static void add(StringBuilder sb, String line) { if (sb.length() > 0) sb.append("\n"); sb.append("• ").append(line); }

    // --------------------------------------------------------------------------------- checks
    static void model(Result r) {
        model = Checks.prop(r.raw, "ro.product.model");
        String csc = Checks.prop(r.raw, "ro.csc.sales_code"), patch = Checks.prop(r.raw, "ro.build.version.security_patch");
        StringBuilder sb = new StringBuilder();
        if ("TUR".equals(csc)) add(sb, "Türkiye yazılımı (TUR): resmi ithal cihazla uyumlu. Yine de IMEI'yi e-Devlet'ten sorgula.");
        else if (!csc.isEmpty()) add(sb, "Yazılım bölgesi " + csc + ": yurt dışı cihaz olabilir. e-Devlet'te IMEI kaydı yoksa 120 gün sonra hat çekmez!");
        Calendar p = ymd(patch.replace("-", ""));
        if (p != null) {
            int age = monthsBetween(p, Calendar.getInstance());
            if (age > 9) add(sb, "Güvenlik yaması " + age + " ay eski: telefon uzun süredir güncellenmemiş (Ayarlar > Yazılım güncelleme).");
            else add(sb, "Yazılım güncel (yama " + age + " ay önce).");
        }
        String rel = release(model);
        if (rel != null) add(sb, Checks.friendly(model) + " " + rel.substring(0, 4) + " yılında çıktı.");
        r.note = sb.toString();
    }

    static void root(Result r) {
        if (r.st == St.FAIL) r.note = "Telefona root atılmış ya da resmi olmayan yazılım yüklenmiş. Knox kalıcı olarak bozulur: Samsung Pay/Wallet, "
                + "Güvenli Klasör ve bazı banka uygulamaları çalışmaz, geri alınamaz. Fiyatı ciddi düşürür.";
        else if (r.st == St.OK) r.note = "Knox sağlam, bootloader kilitli, root yok: yazılım orijinal ve hiç kurcalanmamış.";
        else r.note = "Bilgi okunamadı.";
    }

    static void battery(Result r) {
        String raw = r.raw;
        StringBuilder sb = new StringBuilder();
        String asoc = v(raw, "mSavedBatteryAsoc:\\s*\\[?(-?\\d+)"), usage = v(raw, "mSavedBatteryUsage:\\s*\\[?(-?\\d+)");
        String first = v(raw, "FirstUseDate:\\s*\\[?(\\d{8})"), llb = v(raw, "LLB CAL:\\s*(\\d{8})"), maxT = v(raw, "mSavedBatteryMaxTemp:\\s*\\[?(\\d+)");
        if (asoc != null) {
            int a = Integer.parseInt(asoc);
            add(sb, a >= 90 ? "Pil kapasitesi %" + a + ": iyi durumda." : a >= 80 ? "Pil kapasitesi %" + a + ": yıpranmış ama kullanılabilir, gün sonuna zor yetebilir."
                    : "Pil kapasitesi %" + a + ": değişim gerekli (servis ~1.500-2.500 TL), pazarlıkta kullan.");
        }
        int cycles = usage != null ? Integer.parseInt(usage) / 100 : -1;
        Calendar f = first != null ? ymd(first) : null, l = llb != null ? ymd(llb) : null;
        Calendar now = Calendar.getInstance();
        if (f != null && cycles >= 0) {
            int months = Math.max(1, monthsBetween(f, now));
            add(sb, "Pil " + months + " aydır kullanılıyor, ~" + cycles + " döngü (ayda ~" + (cycles / months) + "; normal 15-35).");
        }
        String rel = release(model);
        Calendar rc = rel != null ? ymd(rel) : null;
        boolean replaced = false;
        if (f != null && l != null && monthsBetween(l, f) > 9) {
            add(sb, "Pil üretildikten " + monthsBetween(l, f) + " ay sonra kullanılmaya başlanmış → rafta beklemiş yedek parça, muhtemelen DEĞİŞTİRİLMİŞ pil.");
            replaced = true;
        }
        if (l != null && rc != null && monthsBetween(rc, l) > 18) {
            add(sb, "Pil, telefon çıktıktan " + monthsBetween(rc, l) + " ay sonra üretilmiş → büyük olasılıkla sonradan takılmış pil.");
            replaced = true;
        }
        if (f != null && !replaced)
            add(sb, "Pil ilk kez " + first.substring(6) + "." + first.substring(4, 6) + "." + first.substring(0, 4)
                    + " tarihinde kullanılmış: faturadaki satış tarihiyle aynı aylarda olmalı. Çok sonraysa pil değişmiştir.");
        if (replaced) { worse(r, St.WARN); add(sb, "Değişmiş pil tek başına kötü değil; ama servis faturası yoksa yan sanayi olabilir (şişme/hızlı bitme riski)."); }
        if (!replaced && f != null && l != null) add(sb, "Pil tarihleri tutarlı: orijinal pil gibi görünüyor.");
        if (maxT != null && Integer.parseInt(maxT) >= 550) {
            add(sb, "Pil geçmişte " + Integer.parseInt(maxT) / 10 + "°C'ye kadar ısınmış (çok yüksek): yoğun oyun/ısınma geçmişi, pil yıpranmasını hızlandırır.");
        }
        r.note = sb.toString();
    }

    // ---- crash/panic deep dive
    static final String[][] KNOWN = {
            {"(?i)kernel panic|unable to handle kernel|\\bBUG:|internal error: oops|kpanic", "Çekirdek (kernel) çökmesi: telefon kendiliğinden yeniden başlamış. Tek sefer önemsiz; sık tekrarlıyorsa anakart/RAM ya da yazılım sorunu."},
            {"(?i)watchdog|hard lockup|soft lockup|hung_task", "Sistem donmuş ve kendini yeniden başlatmış (donma sorunu)."},
            {"(?i)smpl|undervolt|brownout|\\bocp\\b|vdrop|power.?off.?charger", "Ani güç kesilmesi: pil zayıf ya da pil konnektörü gevşek olabilir."},
            {"(?i)thermal|overheat|tj_max|shutdown_temp", "Aşırı ısınma nedeniyle kapanma."},
            {"(?i)\\bcp crash|cp_crash|modem|\\bmdm\\b|cpif|\\bril\\b|silent reset", "Modem (şebeke çipi) çökmesi: sinyal/şebeke kopmaları yaşanabilir."},
            {"(?i)\\bufs\\b|mmc|i/o error|ext4-fs error|f2fs.*error|blk_update_request", "Depolama (hafıza çipi) hatası: ciddi, veri kaybı/donma riski."},
            {"(?i)\\bgpu\\b|mali|kgsl|adreno|sgpu", "Grafik işlemci (GPU) hatası."},
            {"(?i)\\bdsi\\b|\\bpanel\\b|decon|dpu|drm.*crtc|esd", "Ekran sürücüsü hatası: ekran değişmiş/arızalı olabilir."},
            {"(?i)\\bcam(era)?_|is-sensor|camera", "Kamera sürücüsü hatası."},
            {"(?i)abox|adsp|\\baudio\\b", "Ses birimi hatası."},
            {"(?i)fingerprint|\\bfps\\b|qfs|goodix", "Parmak izi sensörü hatası."},
            {"(?i)outofmemory|lowmemorykiller|lmkd|oom", "Bellek dolması (yazılımsal, genelde önemsiz)."},
    };

    static List<String> explain(String text) {
        List<String> out = new ArrayList<>();
        for (String[] k : KNOWN) if (Pattern.compile(k[0]).matcher(text).find()) out.add(k[1]);
        return out;
    }

    static Map<String, Integer> top(String text, String regex) {
        Map<String, Integer> m = new HashMap<>();
        Matcher x = Pattern.compile(regex, Pattern.MULTILINE).matcher(text);
        while (x.find()) m.merge(x.group(1).trim(), 1, Integer::sum);
        return m;
    }

    static String topStr(Map<String, Integer> m, int n) {
        List<Map.Entry<String, Integer>> l = new ArrayList<>(m.entrySet());
        l.sort((a, b) -> b.getValue() - a.getValue());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(n, l.size()); i++) sb.append(i == 0 ? "" : ", ").append(l.get(i).getKey()).append(" (").append(l.get(i).getValue()).append(")");
        return sb.toString();
    }

    static int count(String raw, String tag) {
        Matcher m = Pattern.compile("^\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\S* " + Pattern.quote(tag) + " ", Pattern.MULTILINE).matcher(raw);
        int c = 0; while (m.find()) c++; return c;
    }

    static void dropbox(Result r, Shell sh) throws Exception {
        String raw = r.raw;
        StringBuilder sb = new StringBuilder();
        StringBuilder dig = new StringBuilder();
        Set<String> causes = new LinkedHashSet<>();

        // Samsung: SYSTEM_LAST_KMSG_<n>_<yyyyMMdd>_<HHmmss>_<code>; plain AOSP: SYSTEM_LAST_KMSG
        Matcher km = Pattern.compile("^\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\S* ((?:SYSTEM_LAST_KMSG|KERNEL_PANIC)(?:_\\d+_(\\d{8})_\\d{6}_([A-Z]{2}))?) ",
                Pattern.MULTILINE).matcher(raw);
        List<String> kTags = new ArrayList<>();
        int kmsg = 0, badKm = 0;
        StringBuilder events = new StringBuilder();
        while (km.find()) {
            kmsg++;
            if (!kTags.contains(km.group(1))) kTags.add(km.group(1));
            if (km.group(3) != null) {
                String[] mean = Checks.resetCode(km.group(3));
                if (mean[1].equals("bad")) badKm++;
                String d = km.group(2);
                events.append("\n  ").append(d.substring(6)).append(".").append(d.substring(4, 6)).append(" → ").append(km.group(3)).append(": ").append(mean[0]);
            }
        }
        if (kmsg > 0) {
            StringBuilder cmd = new StringBuilder();
            for (String t : kTags) if (t.matches("[A-Za-z0-9_]+")) cmd.append("dumpsys dropbox --print ").append(t).append(" 2>/dev/null; ");
            String k = sh.run("{ " + cmd + "} | grep -aiE "
                    + "'^20[0-9][0-9]-|PonReason|BootReason:|panic|unable to handle|BUG:|oops|watchdog|lockup|smpl|undervolt|ocp|thermal|cp crash|"
                    + "i/o error|ext4-fs error|f2fs.*error|ufs.*(error|fail|abort)|reset reason|Last boot reason' | grep -v avb_slot | tail -n 80", 60);
            dig.append("\n== Kernel / bootloader log satırları ==\n").append(k);
            List<String> kc = explain(k.replaceAll("(?im)^.*(PonReason|samsung_panel_reset|max77705_set_watchdog_timer|low_temp_reset).*$", ""));
            causes.addAll(kc);
            if (events.length() > 0) add(sb, "Beklenmedik yeniden başlamalar:" + events);
            else add(sb, kmsg + " kernel kaydı (önceki açılıştan kalan log).");
            int hard = Checks.count(k, "PonReason.HARD_RESET = 1"), smpl = Checks.count(k, "PonReason.SMPL = 1");
            if (smpl > 0) { causes.add("SMPL: ani güç kesilmesi – pil zayıf ya da pil konnektörü temassız."); badKm++; }
            if (hard > 0) add(sb, hard + " açılışta donanım 'HARD RESET' ile başlamış (temiz kapanma değil: panik/donma ya da zorla yeniden başlatma).");
            if (badKm > 0) causes.add("Çekirdek (kernel) çökmesi / donma: telefon kendiliğinden yeniden başlıyor. Kısa sürede birden fazlaysa anakart, RAM ya da depolama (UFS) arızası düşünülür.");
        }
        // file-system repairs after boot = data partition was left inconsistent (unclean reset or flash errors)
        if (count(raw, "SYSTEM_FSCK") > 0) {
            String f = sh.run("dumpsys dropbox --print SYSTEM_FSCK 2>/dev/null | grep -aiE '^20[0-9][0-9]-|userdata|Corrupt|WAS MODIFIED|Free space|error' "
                    + "| grep -viE 'carrier|superblock|e2fsck -b|might try' | tail -n 40", 40);
            dig.append("\n== Dosya sistemi onarımları ==\n").append(f);
            int fixed = Checks.count(f, "WAS MODIFIED"), corrupt = Checks.count(f, "Corrupt");
            if (fixed > 0 || corrupt > 0) {
                add(sb, fixed + " açılışta veri bölümü (userdata) BOZUK bulunup onarılmış" + (corrupt > 0 ? " ('Corrupted' kaydı " + corrupt + ")" : "") + ".");
                causes.add("Dosya sistemi bozulması: ani kapanmalardan ya da hafıza çipinin (UFS) hatalı okuma/yazmasından olur. Panikle birlikteyse depolama arızası şüphesi güçlü.");
                badKm++;
            }
            String free = v(f, "Free space:\\s*(\\d+) MB");
            if (free != null && Integer.parseInt(free) < 6000) add(sb, "fsck'e göre boş alan sadece " + free + " MB.");
        }
        int wd = count(raw, "system_server_watchdog");
        if (wd > 0) {
            String w = sh.run("dumpsys dropbox --print system_server_watchdog 2>/dev/null | grep -E 'Subject|Blocked in|Watchdog' | tail -n 20", 30);
            dig.append("\n== Watchdog ==\n").append(w);
            causes.add("Sistem donmuş ve kendini yeniden başlatmış (donma sorunu).");
            add(sb, wd + " sistem donması (watchdog). " + Optional.ofNullable(v(w, "Subject:\\s*(.*)")).map(s -> "Neden: " + cut(s, 100)).orElse(""));
        }
        int ss = count(raw, "system_server_crash") + count(raw, "system_server_native_crash");
        if (ss > 0) {
            String s = sh.run("for t in system_server_crash system_server_native_crash; do dumpsys dropbox --print $t 2>/dev/null; done | grep -E 'Exception|Caused by|signal|Abort' | tail -n 20", 30);
            dig.append("\n== system_server ==\n").append(s);
            causes.addAll(explain(s));
            add(sb, ss + " sistem çökmesi (ekran kararıp logo ile yeniden açılma). " + Optional.ofNullable(v(s, "((?:java|android)\\S*(?:Exception|Error)[^\\n]*)")).map(e -> "Hata: " + cut(e, 100)).orElse(""));
        }
        int tomb = count(raw, "SYSTEM_TOMBSTONE");
        if (tomb > 0) {
            String t = sh.run("dumpsys dropbox --print SYSTEM_TOMBSTONE 2>/dev/null | grep -E '^(Cmdline:|signal |Abort message)|>>> ' | tail -n 60", 30);
            dig.append("\n== Native çökmeler ==\n").append(t);
            Map<String, Integer> procs = top(t, ">>> (\\S+) <<<");
            causes.addAll(explain(String.join(" ", procs.keySet())));
            int bus = Checks.count(t, "SIGBUS") + Checks.count(t, "signal 7 ");
            if (bus > 0) {
                add(sb, bus + " 'SIGBUS / Bus error' çökmesi: dosya okunurken depolama hata verdi.");
                causes.add("SIGBUS: hafıza çipinden okuma hatası ya da depolama tamamen dolu olduğu için yazılamaması. Depolama arızasının tipik işareti.");
                badKm++;
            }
            if (t.contains("HAL died") || t.contains("DEAD_OBJECT")) add(sb, "Donanım servisi (HAL) çökmesi var: " + topStr(procs, 2) + ".");
            add(sb, tomb + " native çökme. En çok: " + (procs.isEmpty() ? "?" : topStr(procs, 3)) + ". Tek bir uygulamaysa donanım değil, o uygulamanın sorunu.");
        }
        int app = count(raw, "data_app_crash") + count(raw, "system_app_crash");
        if (app > 0) {
            String a = sh.run("for t in data_app_crash system_app_crash; do dumpsys dropbox --print $t 2>/dev/null; done | grep -E '^Process:' | tail -n 100", 30);
            Map<String, Integer> procs = top(a, "^Process:\\s*(\\S+)");
            add(sb, app + " uygulama çökmesi. En çok: " + (procs.isEmpty() ? "?" : topStr(procs, 3)) + " (yazılımsal, donanım değil).");
        }
        int anr = count(raw, "data_app_anr") + count(raw, "system_app_anr") + count(raw, "system_server_anr");
        if (anr > 5) add(sb, anr + " donma/yanıt vermeme (ANR). Çoksa telefon kasıyor olabilir: hafıza dolu ya da yavaş depolama.");

        if (!causes.isEmpty()) {
            sb.append("\n\nOlası anlamı:");
            for (String c : causes) sb.append("\n→ ").append(c);
        }
        int serious = badKm + wd + ss;
        sb.append("\n\nSONUÇ: ");
        if (serious == 0 && kmsg == 0) {
            sb.append("Panik, donma, dosya sistemi bozulması ya da sistem çökmesi kaydı yok.\n"
                    + "Not: Samsung bu kayıtları sadece birkaç gün/hafta tutar ve sıfırlamada silinir. Temiz sonuç uzun geçmişi kanıtlamaz.");
        } else if (serious == 0) {
            sb.append("Kernel kayıtları normal yeniden başlatmalara ait görünüyor.");
        } else if (serious == 1) {
            sb.append("1 ciddi olay var. Tek seferlik olabilir ama satıcıya 'kendi kendine kapanıyor mu?' diye sor.");
            worse(r, St.WARN);
        } else {
            sb.append("Kısa sürede " + serious + " ciddi olay (panik / dosya sistemi bozulması / okuma hatası). "
                    + "Bu tablo donanım (özellikle depolama çipi/anakart) arızasına işaret ediyor. Bu telefonu alma ya da fiyatı buna göre konuş; "
                    + "anakart/UFS tamiri ekran fiyatına yakın olabilir.");
            r.st = St.FAIL;
        }
        r.note = sb.toString();
        if (dig.length() > 0) r.raw = r.raw + "\n\n===== DETAY =====" + dig;
    }

    static String cut(String s, int n) { s = s.trim(); return s.length() > n ? s.substring(0, n) + "…" : s; }

    // ---- boot reasons
    static final String[][] BOOT = {
            {"abort-staged", "bekleyen sistem güncellemesi iptal edilip geri alındı (genelde beklenmedik kapanma/çökme sonrası olur)", "warn"},
            {"ota", "yazılım güncellemesi", "ok"}, {"recovery", "kurtarma modu (güncelleme/sıfırlama)", "ok"},
            {"factory", "fabrika ayarlarına sıfırlama", "info"}, {"userrequested", "kullanıcı yeniden başlattı", "ok"},
            {"shell", "bilgisayardan yeniden başlatma", "ok"}, {"adb", "bilgisayardan yeniden başlatma", "ok"},
            {"lpm", "kapalıyken şarja takılıp açılış", "ok"}, {"battery", "pil bitti, kapandı", "ok"},
            {"thermal", "AŞIRI ISINMA ile kapanma", "warn"}, {"panic", "ÇEKİRDEK ÇÖKMESİ (kendi kendine yeniden başladı)", "bad"},
            {"watchdog", "DONMA, sistem kendini yeniden başlattı", "bad"}, {"wdt", "DONMA (donanım watchdog)", "bad"},
            {"smpl", "ANİ GÜÇ KESİLMESİ (pil/konnektör)", "bad"}, {"undervolt", "DÜŞÜK VOLTAJ kapanması (pil zayıf)", "bad"},
            {"ocp", "AŞIRI AKIM koruması (pil/anakart)", "bad"}, {"long", "tuşa uzun basarak zorla kapatma (donduğu için olabilir)", "warn"},
            {"hard", "zorla yeniden başlatma", "warn"}, {"cold", "soğuk başlatma", "ok"}, {"reboot", "yeniden başlatma", "ok"},
            {"shutdown", "kapatma", "ok"},
    };

    static String[] bootMeaning(String reason) {
        String low = reason.toLowerCase(Locale.ROOT);
        for (String[] b : BOOT) if (low.contains(b[0])) return b;
        return new String[]{"", "bilinmeyen neden", "info"};
    }

    static void boot(Result r) {
        String raw = r.raw;
        StringBuilder sb = new StringBuilder();
        String block = v(raw, "persist\\.sys\\.boot\\.reason\\.history=([\\s\\S]*?)\\n(?:ro\\.boot\\.reset_reason|---up)");
        int bad = 0, warn = 0;
        if (block != null) {
            Matcher m = Pattern.compile("(?:^|\\s)([A-Za-z_][\\w,\\-]*?),(\\d{9,})(?=\\s|$)").matcher(block);
            SimpleDateFormat df = new SimpleDateFormat("dd.MM.yyyy", Locale.ROOT);
            int n = 0;
            StringBuilder hist = new StringBuilder();
            while (m.find() && n++ < 10) {
                String[] mean = bootMeaning(m.group(1));
                if (mean[2].equals("bad")) bad++;
                if (mean[2].equals("warn")) warn++;
                hist.append("\n  ").append(df.format(new Date(Long.parseLong(m.group(2)) * 1000))).append(" – ").append(m.group(1)).append(": ").append(mean[1]);
            }
            if (hist.length() > 0) sb.append("Son açılışlar:").append(hist);
        }
        String cur = v(raw, "^sys\\.boot\\.reason=(.*)$");
        if (sb.length() == 0 && cur != null && !cur.isEmpty()) {
            String[] mean = bootMeaning(cur.trim());
            sb.append("Son açılış: ").append(cur).append(" → ").append(mean[1]);
            if (mean[2].equals("bad")) bad++;
            if (mean[2].equals("warn")) warn++;
        }
        int days = 0;
        Matcher d = Pattern.compile(" up\\s+(\\d+)\\s+day").matcher(raw);
        if (d.find()) days = Integer.parseInt(d.group(1));
        String up = null;
        Matcher hm = Pattern.compile(" up\\s+(?:\\d+\\s+days?,\\s*)?(\\d+):(\\d+)").matcher(raw);
        Matcher mn = Pattern.compile(" up\\s+(?:\\d+\\s+days?,\\s*)?(\\d+)\\s+min").matcher(raw);
        if (hm.find()) up = (days > 0 ? days + " gün " : "") + Integer.parseInt(hm.group(1)) + " saat";
        else if (mn.find()) up = (days > 0 ? days + " gün " : "") + mn.group(1) + " dakika";
        else if (days > 0) up = days + " gün";
        String cnt = v(raw, "---cnt\\s*\\n(\\d+)");
        sb.append("\n");
        if (up != null) sb.append("\n• Telefon şu an ").append(up.trim()).append(" süredir açık").append(days >= 2 ? " — uzun süre kesintisiz çalışması iyi işaret." : ".");
        if (cnt != null) sb.append("\n• Toplam açılış sayısı: ").append(cnt).append(" (ömür boyu; yüzlerce olması da normal).");
        if (bad > 0) {
            sb.append("\n• ⚠ Geçmişte ").append(bad).append(" anormal kapanma/yeniden başlama var (panik, donma veya güç kesilmesi). Satıcıya sor; tekrarlıyorsa anakart/pil sorunu olabilir.");
            worse(r, bad >= 2 ? St.FAIL : St.WARN);
        } else if (warn > 0) {
            sb.append("\n• Olağandışı yeniden başlama kaydı var (yukarıdaki listeye bak). Tek seferse önemsiz, tekrarlıyorsa sorun.");
            worse(r, St.WARN);
        } else sb.append("\n• Tüm açılışlar normal nedenli (güncelleme, şarj, kullanıcı).");
        r.note = sb.toString().trim();
    }

    static void crashLog(Result r) {
        if (r.st == St.NODATA) { r.note = "Son açılıştan beri çökme yok ya da telefon yeni açılmış."; return; }
        Map<String, Integer> p = top(r.raw, "(?:Process:\\s*|>>> )(\\S+)");
        StringBuilder sb = new StringBuilder();
        if (!p.isEmpty()) add(sb, "Çöken: " + topStr(p, 4));
        boolean sys = r.raw.contains("system_server");
        add(sb, sys ? "Sistem servisi çökmüş: telefon kısa süreli donup yeniden başlamış olabilir."
                : "Sadece uygulama çökmeleri: yazılımsal, donanım arızası işareti değil.");
        add(sb, "Bu kayıt sadece son açılıştan beri tutulur.");
        r.note = sb.toString();
    }

    static void mdm(Result r) {
        String kg = v(r.raw, "---kg\\s*\\n(.*)");
        StringBuilder sb = new StringBuilder();
        if (kg != null) {
            String k = kg.toLowerCase(Locale.ROOT);
            if (k.contains("completed")) add(sb, "KnoxGuard 'Completed': taksitli satış kilidi yok ya da ödemesi bitmiş. Sorun yok.");
            else if (k.contains("active")) add(sb, "KnoxGuard 'Active': telefon taksitli/finanslı satılmış ve ödemesi sürüyor! Ödeme kesilirse uzaktan kilitlenir. ALMA.");
            else if (k.contains("lock")) add(sb, "KnoxGuard kilitli: telefon finans şirketince kilitlenmiş. ALMA.");
            else if (k.contains("prenormal") || k.contains("checking")) add(sb, "KnoxGuard '" + kg + "': kayıt yok/normal durum.");
            else if (!kg.trim().isEmpty()) add(sb, "KnoxGuard durumu: " + kg);
            else add(sb, "KnoxGuard bilgisi yok (normal cihazlarda boş olabilir).");
        }
        add(sb, r.st == St.FAIL ? "Şirket yönetiminde (MDM) bir telefon: sıfırlansa bile şirket tekrar kilitleyebilir. Satıcıdan kurumdan çıkarıldığına dair belge iste."
                : "Şirket/okul yönetimi (MDM) yok.");
        r.note = sb.toString();
    }

    static void display(Result r) {
        StringBuilder sb = new StringBuilder();
        Set<String> fps = new TreeSet<>();
        Matcher m = Pattern.compile("fps=(\\d+)").matcher(r.raw);
        while (m.find()) fps.add(m.group(1));
        Matcher res = Pattern.compile("(\\d{3,4}) x (\\d{3,4})").matcher(r.raw);
        if (res.find()) add(sb, "Çözünürlük: " + res.group(1) + "x" + res.group(2));
        if (!fps.isEmpty()) {
            add(sb, "Desteklenen yenileme hızları: " + String.join("/", fps) + " Hz");
            if (fps.contains("120")) add(sb, "120 Hz destekleniyor (orijinal ekranlarda olması gereken).");
            else add(sb, "⚠ 120 Hz görünmüyor: bu model 120 Hz destekliyorsa ekran yan sanayi olabilir.");
        }
        add(sb, "Ekran kimliği Android tarafından gizleniyor. Değişimi anlamak için: parmak izi hızı, gri ekranda ton farkı/sarılık, "
                + "kenarlarda boşluk, düşük parlaklıkta titreme. Ayarlar > Telefon hakkında > Durum'da 'onarılmış parça' uyarısı da olabilir.");
        r.note = sb.toString();
    }

    static String biometricNote(Result r) {
        if (r.st == St.WARN) return "Parmak izi okuyucu sık reddediyor ya da çökmüş. Ekran altı sensör, yan sanayi ekranlarda kötü çalışır: ekran değişmiş olabilir.";
        if (r.st == St.OK) return "Parmak izi geçmişte düzgün çalışmış, ret oranı normal (%20 altı iyi).";
        return "Yeterli kullanım geçmişi yok. Kendin bir parmak kaydedip 5-6 kez kilit açarak dene.";
    }

    static void sensors(Result r) {
        String low = r.raw.toLowerCase(Locale.ROOT);
        String[][] need = {
                {"accel", "İvmeölçer", "ekran dönmez, adım sayar çalışmaz"},
                {"gyro", "Jiroskop", "oyun/VR/panorama düzgün çalışmaz"},
                {"proximity", "Yakınlık", "görüşmede ekran kapanmaz (ekran değişiminde sık bozulur)"},
                {"light", "Işık", "otomatik parlaklık çalışmaz"},
                {"magnet", "Pusula", "harita yönü yanlış gösterir"}};
        StringBuilder sb = new StringBuilder();
        List<String> miss = new ArrayList<>();
        for (String[] n : need) if (!low.contains(n[0])) miss.add(n[1] + " yok → " + n[2]);
        if (low.trim().isEmpty()) { r.note = "Sensör listesi okunamadı."; return; }
        if (miss.isEmpty()) {
            add(sb, "Temel sensörlerin hepsi sistemde kayıtlı (ivme, jiroskop, yakınlık, ışık, pusula).");
            worse(r, St.OK);
            r.st = St.OK;
        } else {
            for (String s : miss) add(sb, s);
            worse(r, St.WARN);
        }
        add(sb, "Sensörün listede olması çalıştığını kanıtlamaz: *#0# > Sensor ya da Samsung Members tanılama ile elle dene.");
        r.note = sb.toString();
    }

    static void storage(Result r) {
        StringBuilder sb = new StringBuilder();
        Matcher df = Pattern.compile("(\\d+(?:\\.\\d+)?)([GM])\\s+(\\d+(?:\\.\\d+)?)([GM])\\s+(\\d+(?:\\.\\d+)?)([GM])\\s+(\\d+)%").matcher(r.raw);
        if (df.find()) {
            int pct = Integer.parseInt(df.group(7));
            add(sb, "Toplam " + df.group(1) + df.group(2) + "B, dolu %" + pct + ", boş " + df.group(5) + df.group(6) + "B.");
            if (pct >= 95) {
                add(sb, "⚠ Hafıza %" + pct + " dolu: bu seviyede telefon ciddi kasar, uygulamalar çöker, güncellemeler kurulamaz. "
                        + "Çökmelerin bir kısmı bundan olabilir; sıfırlama sonrası tekrar test et.");
                worse(r, St.WARN);
            } else if (pct >= 90) add(sb, "Hafıza neredeyse dolu: telefon kasabilir. Sıfırlama sonrası düzelir.");
        }
        String lat = v(r.raw, "Latency:\\s*(\\d+)ms");
        if (lat != null) {
            int l = Integer.parseInt(lat);
            add(sb, "Yazma gecikmesi " + l + " ms" + (l <= 10 ? " — normal." : l <= 50 ? " — normal." : " — YAVAŞ, depolama yıpranmış olabilir."));
            if (l > 50) worse(r, St.WARN);
            else if (r.st == St.INFO) r.st = St.OK;
        }
        String speed = v(r.raw, "Recent Disk Write Speed \\(kB/s\\) = (\\d+)");
        if (speed != null && !"0".equals(speed)) {
            int mb = Integer.parseInt(speed) / 1024;
            add(sb, "Son ölçülen yazma hızı: " + mb + " MB/s" + (mb < 30 ? " — DÜŞÜK (UFS 3.x'te yüzlerce MB/s beklenir). Dolu hafıza ya da yıpranmış çip." : ""));
            if (mb < 30) worse(r, St.WARN);
        }
        if (r.raw.contains("SYSTEM_FSCK")) add(sb, "Dosya sistemi onarım kaydı var: hafıza hatası belirtisi olabilir.");
        add(sb, "Hafıza çipinin ömür bilgisi Samsung'da gizli; yukarıdaki hız/gecikme dolaylı bir sağlık göstergesi.");
        r.note = sb.toString();
    }

    static void thermal(Result r) {
        StringBuilder sb = new StringBuilder();
        Matcher m = Pattern.compile("mValue=([0-9.]+), mType=\\d+, mName=(\\w+)").matcher(r.raw);
        double ap = -1, bat = -1;
        while (m.find()) {
            double t = Double.parseDouble(m.group(1));
            if (m.group(2).equals("AP") && ap < 0) ap = t;
            if (m.group(2).equals("BAT") && bat < 0) bat = t;
        }
        if (ap > 0) add(sb, "İşlemci " + ap + "°C" + (ap > 65 ? " — boşta çok sıcak! Arka planda bir şey çalışıyor olabilir ya da soğutma sorunlu." : ap > 50 ? " — biraz ılık (şarjda/kullanımda normal)." : " — normal."));
        if (bat > 0) add(sb, "Pil " + bat + "°C" + (bat > 42 ? " — sıcak, şarjdan çıkarıp tekrar bak." : " — normal."));
        if (ap > 65 || bat > 45) worse(r, St.WARN);
        String status = v(r.raw, "Thermal Status:\\s*(\\d+)");
        if ("0".equals(status)) add(sb, "Isıl kısıtlama yok (performans tam).");
        else if (status != null) add(sb, "Isıl kısıtlama seviyesi " + status + ": telefon ısındığı için yavaşlatıyor. Biraz soğuyunca tekrar test et.");
        r.note = sb.toString();
    }

    static void radio(Result r) {
        StringBuilder sb = new StringBuilder();
        String raw = r.raw;
        String sim = v(raw, "---sim\\s*\\n(.*)");
        if (sim != null) {
            if (sim.contains("ABSENT") && !sim.contains("LOADED") && !sim.contains("READY")) add(sb, "SIM takılı değil: arama/şebeke testi için kendi SIM'ini tak.");
            else if (sim.contains("LOADED") || sim.contains("READY")) add(sb, "SIM okunuyor (SIM yuvası çalışıyor).");
            else if (sim.contains("NOT_READY") || sim.contains("PIN")) add(sb, "SIM hazır değil / PIN bekliyor.");
        }
        String voice = v(raw, "mVoiceRegState=\\d+\\((\\w+)\\)");
        if (voice != null) {
            if (voice.equals("IN_SERVICE")) add(sb, "Şebekeye kayıtlı: arama yapılabilir.");
            else if (sim != null && sim.contains("LOADED")) add(sb, "SIM görünüyor ama şebekeye kayıtlı değil (" + voice + "). Hat aktif değilse normal; "
                    + "kendi aktif SIM'inle dene, yine kayıt olmuyorsa anten/modem ya da IMEI kaydı sorunu.");
        }
        String rsrp = v(raw, "rsrp=(-\\d+)");
        if (rsrp != null) {
            int p = Integer.parseInt(rsrp);
            add(sb, "Sinyal (RSRP) " + p + " dBm: " + (p > -95 ? "iyi" : p > -110 ? "orta" : "zayıf (yer kaynaklı olabilir, başka telefonla karşılaştır)"));
        }
        if (raw.contains("IWLAN")) add(sb, "Ağ türü IWLAN: Wi-Fi arama kullanılıyor.");
        add(sb, "Wi-Fi, Bluetooth ve NFC'nin açılabilmesi çipin tanındığını gösterir; gerçek test için internete gir, BT kulaklık bağla.");
        r.note = sb.toString();
    }
}
