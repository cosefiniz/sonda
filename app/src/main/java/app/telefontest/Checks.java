package app.telefontest;

import java.util.*;
import java.util.regex.*;

/** All automatic checks. Each runs shell commands on the target over ADB and judges the output. */
public class Checks {
    public enum St { OK, WARN, FAIL, INFO, NODATA }

    public static class Result {
        public final String title; public St st; public String summary; public String raw; public String note = "";
        Result(String t, St s, String sum, String raw) { title = t; st = s; summary = sum; this.raw = raw; }
    }

    public interface Shell { String run(String cmd, int timeoutSec) throws Exception; }

    public interface Check { Result run(Shell sh) throws Exception; }

    public static final String[] NAMES = {
        "Model / yazılım", "Root · Knox · bootloader", "Pil sağlığı ve döngü", "Panik / çökme geçmişi (dropbox)",
        "Yeniden başlama nedeni", "Son çökme kayıtları (logcat)", "Hesaplar (FRP riski)", "Kurumsal / taksit kilidi (MDM, KnoxGuard)",
        "Ekran paneli bilgisi", "Kameralar", "Parmak izi / biyometrik", "Sensörler", "Depolama", "Sıcaklık / ısıl kısıtlama",
        "Şebeke · Wi-Fi · BT · NFC"
    };

    public static List<Check> all() {
        return Arrays.asList(
            Checks::model, Checks::root, Checks::battery, Checks::dropbox, Checks::bootReason, Checks::crashLog,
            Checks::accounts, Checks::mdm, Checks::display, Checks::camera, Checks::biometric, Checks::sensors,
            Checks::storage, Checks::thermal, Checks::radio);
    }

    static String prop(String all, String key) {
        Matcher m = Pattern.compile("\\[" + Pattern.quote(key) + "\\]: \\[([^\\]]*)\\]").matcher(all);
        return m.find() ? m.group(1) : "";
    }

    static String val(String text, String regex) {
        Matcher m = Pattern.compile(regex, Pattern.MULTILINE).matcher(text);
        return m.find() ? m.group(1).trim() : null;
    }

    static boolean empty(String s) { return s == null || s.trim().isEmpty(); }

    // ---------------------------------------------------------------------------------------------
    static Result model(Shell sh) throws Exception {
        String p = sh.run("getprop", 15);
        String model = prop(p, "ro.product.model"), name = prop(p, "ro.product.name");
        String pda = prop(p, "ro.build.PDA"), rel = prop(p, "ro.build.version.release");
        String patch = prop(p, "ro.build.version.security_patch"), csc = prop(p, "ro.csc.sales_code");
        String country = prop(p, "ro.csc.country_code"), first = prop(p, "ro.product.first_api_level");
        String nice = friendly(model);
        String sum = (nice.isEmpty() ? "" : nice + "\n") + "Model kodu: " + model + " (" + name + ")\nAndroid " + rel + " · Yama: " + patch
                + "\nYazılım: " + pda + "\nCSC: " + csc + " " + country + " · İlk API: " + first
                + "\n→ Kutu/fatura üzerindeki modelle aynı mı bak.";
        return new Result(NAMES[0], model.isEmpty() ? St.NODATA : St.INFO, sum, p);
    }

    /** Model code → marketing name for common Samsung flagships. */
    public static String friendly(String m) {
        String[][] t = {{"SM-S901", "Galaxy S22"}, {"SM-S906", "Galaxy S22+"}, {"SM-S908", "Galaxy S22 Ultra"},
                {"SM-S911", "Galaxy S23"}, {"SM-S916", "Galaxy S23+"}, {"SM-S918", "Galaxy S23 Ultra"}, {"SM-S711", "Galaxy S23 FE"},
                {"SM-S921", "Galaxy S24"}, {"SM-S926", "Galaxy S24+"}, {"SM-S928", "Galaxy S24 Ultra"}, {"SM-S721", "Galaxy S24 FE"},
                {"SM-S931", "Galaxy S25"}, {"SM-S936", "Galaxy S25+"}, {"SM-S938", "Galaxy S25 Ultra"},
                {"SM-G991", "Galaxy S21"}, {"SM-G996", "Galaxy S21+"}, {"SM-G998", "Galaxy S21 Ultra"}, {"SM-G990", "Galaxy S21 FE"}};
        for (String[] r : t) if (m.startsWith(r[0])) return r[1];
        return "";
    }

    static Result root(Shell sh) throws Exception {
        String raw = sh.run("for k in ro.boot.warranty_bit ro.warranty_bit ro.boot.verifiedbootstate ro.boot.flash.locked "
                + "ro.boot.vbmeta.device_state ro.boot.veritymode sys.oem_unlock_allowed ro.boot.em.status ro.debuggable ro.secure; "
                + "do echo \"$k=$(getprop $k)\"; done; echo ---su; which su; ls /system/xbin/su /system/bin/su /sbin/su 2>/dev/null; "
                + "echo ---pkgs; pm list packages | grep -iE 'magisk|supersu|kernelsu|apatch|lsposed|xposed'; echo ---end", 20);
        String wb = val(raw, "^ro\\.boot\\.warranty_bit=(.*)$"), wb2 = val(raw, "^ro\\.warranty_bit=(.*)$");
        String vbs = val(raw, "^ro\\.boot\\.verifiedbootstate=(.*)$"), lock = val(raw, "^ro\\.boot\\.flash\\.locked=(.*)$");
        String dev = val(raw, "^ro\\.boot\\.vbmeta\\.device_state=(.*)$"), oem = val(raw, "^sys\\.oem_unlock_allowed=(.*)$");
        String su = raw.substring(raw.indexOf("---su") + 5, raw.indexOf("---pkgs")).trim();
        String pk = raw.substring(raw.indexOf("---pkgs") + 7, raw.indexOf("---end")).trim();
        List<String> bad = new ArrayList<>();
        if ("1".equals(wb) || "1".equals(wb2)) bad.add("Knox bozulmuş (warranty_bit=1) → root/özel yazılım yüklenmiş");
        if (!empty(vbs) && !"green".equals(vbs)) bad.add("Verified boot: " + vbs + " (green olmalı)");
        if ("0".equals(lock)) bad.add("Bootloader kilidi açık");
        if ("unlocked".equals(dev)) bad.add("vbmeta unlocked");
        if (!empty(su)) bad.add("su bulundu: " + su);
        if (!empty(pk)) bad.add("Root paketleri: " + pk.replace("package:", ""));
        String sum = "warranty_bit=" + nz(wb) + "/" + nz(wb2) + " · boot=" + nz(vbs) + " · kilit=" + nz(lock) + " · OEM unlock izni=" + nz(oem);
        if (bad.isEmpty()) return new Result(NAMES[1], empty(wb) && empty(vbs) ? St.NODATA : St.OK, sum + "\nRoot izi yok.", raw);
        return new Result(NAMES[1], St.FAIL, sum + "\n✖ " + String.join("\n✖ ", bad), raw);
    }

    static String nz(String s) { return empty(s) ? "?" : s; }

    static Result battery(Shell sh) throws Exception {
        String raw = sh.run("dumpsys battery; echo ---sys; cd /sys/class/power_supply/battery 2>/dev/null && for f in "
                + "battery_cycle fg_asoc fg_full_voltage batt_full_capacity charge_full charge_full_design cycle_count "
                + "batt_misc_event health temp voltage_now current_now batt_type; do [ -r $f ] && echo \"$f=$(cat $f 2>/dev/null)\"; done", 20);
        String asoc = val(raw, "mSavedBatteryAsoc:\\s*\\[?(-?\\d+)");
        String usage = val(raw, "mSavedBatteryUsage:\\s*\\[?(-?\\d+)");
        String bsoh = val(raw, "mSavedBatteryBsoh:\\s*\\[?(-?\\d+)");
        String llb = val(raw, "LLB CAL:\\s*(\\d{8})");
        String maxT = val(raw, "mSavedBatteryMaxTemp:\\s*\\[?(\\d+)");
        String level = val(raw, "^\\s*level:\\s*(\\d+)");
        String temp = val(raw, "^\\s*temperature:\\s*(\\d+)");
        String health = val(raw, "^\\s*health:\\s*(\\d+)");
        String cyc = val(raw, "^battery_cycle=(\\d+)");
        String first = val(raw, "FirstUseDate:\\s*\\[?(\\d{8})");
        StringBuilder s = new StringBuilder();
        St st = St.INFO;
        if (!empty(asoc)) {
            int a = Integer.parseInt(asoc);
            s.append("Pil sağlığı (ASOC): %").append(a);
            st = a >= 90 ? St.OK : a >= 80 ? St.WARN : St.FAIL;
        } else s.append("ASOC alanı yok");
        if (!empty(bsoh)) s.append(" · BSOH: ").append(bsoh);
        int cycles = -1;
        if (!empty(usage)) { cycles = Integer.parseInt(usage) / 100; s.append("\nŞarj döngüsü ≈ ").append(cycles).append(" (usage ").append(usage).append(")"); }
        if (!empty(cyc)) s.append("\nbattery_cycle (sys): ").append(cyc);
        if (!empty(first)) s.append("\nPil ilk kullanım: ").append(first);
        if (!empty(llb)) s.append(" · Pil üretim (LLB CAL): ").append(llb);
        if (!empty(maxT)) s.append("\nKayıtlı en yüksek pil sıcaklığı: ").append(Integer.parseInt(maxT) / 10.0).append("°C");
        s.append("\nℹ İlk kullanım tarihi telefonun satış tarihinden çok sonraysa pil değişmiş olabilir.");
        if (!empty(level)) s.append("\nŞarj: %").append(level);
        if (!empty(temp)) s.append(" · Sıcaklık: ").append(Integer.parseInt(temp) / 10.0).append("°C");
        if (!empty(health) && !"2".equals(health)) { s.append("\n⚠ health kodu ").append(health).append(" (2=iyi)"); if (st == St.OK) st = St.WARN; }
        if (cycles >= 0 && cycles < 50) s.append("\nℹ Döngü çok düşükse ve telefon 2-3 yaşındaysa pil değişmiş olabilir.");
        if (empty(asoc) && empty(usage)) st = St.NODATA;
        return new Result(NAMES[2], st, s.toString(), raw);
    }

    static final String[] BAD_TAGS = {"SYSTEM_LAST_KMSG", "SYSTEM_TOMBSTONE", "system_server_crash", "system_server_watchdog",
            "system_server_anr", "system_server_native_crash", "SYSTEM_RESTART", "SYSTEM_FSCK", "SYSTEM_AUDIT", "system_server_lowmem",
            "SYSTEM_RECOVERY_KMSG", "system_app_native_crash", "system_app_crash", "data_app_crash", "data_app_native_crash",
            "system_app_anr", "data_app_anr", "SYSTEM_BOOT", "KERNEL_PANIC", "SYSTEM_SHUTDOWN"};

    static Result dropbox(Shell sh) throws Exception {
        String raw = sh.run("dumpsys dropbox", 45);
        Map<String, Integer> cnt = new TreeMap<>();
        Map<String, String> last = new HashMap<>();
        Matcher m = Pattern.compile("^(\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d)\\S* (\\S+) ", Pattern.MULTILINE).matcher(raw);
        String oldest = null;
        Map<String, Integer> resetTypes = new TreeMap<>();
        while (m.find()) {
            String tag = m.group(2);
            // Samsung names these SYSTEM_LAST_KMSG_<n>_<date>_<time>_<KP|RP|WP...>
            Matcher sk = Pattern.compile("^SYSTEM_LAST_KMSG(?:_\\d+_\\d{8}_\\d{6}_([A-Z]{2}))?$").matcher(tag);
            if (sk.find()) {
                if (sk.group(1) != null) resetTypes.merge(sk.group(1), 1, Integer::sum);
                tag = "SYSTEM_LAST_KMSG";
            }
            if (tag.startsWith("SYSTEM_TOMBSTONE_PROTO")) continue; // duplicate of SYSTEM_TOMBSTONE
            cnt.merge(tag, 1, Integer::sum);
            last.put(tag, m.group(1));
            if (oldest == null) oldest = m.group(1);
        }
        if (cnt.isEmpty()) return new Result(NAMES[3], St.NODATA, "Kayıt yok / okunamadı. (Telefon yeni sıfırlandıysa geçmiş silinmiş olur, temiz sayılmaz.)", raw);
        int badResets = 0;
        StringBuilder rt = new StringBuilder();
        for (Map.Entry<String, Integer> e : resetTypes.entrySet()) {
            String[] mean = resetCode(e.getKey());
            rt.append("\n  ").append(e.getKey()).append(" × ").append(e.getValue()).append(": ").append(mean[0]);
            if (mean[1].equals("bad")) badResets += e.getValue();
        }
        int fsck = cnt.getOrDefault("SYSTEM_FSCK", 0);
        int kmsg = cnt.getOrDefault("SYSTEM_LAST_KMSG", 0), tomb = cnt.getOrDefault("SYSTEM_TOMBSTONE", 0);
        int ssCrash = cnt.getOrDefault("system_server_crash", 0) + cnt.getOrDefault("system_server_native_crash", 0);
        int wd = cnt.getOrDefault("system_server_watchdog", 0), restart = cnt.getOrDefault("SYSTEM_RESTART", 0);
        int panic = cnt.getOrDefault("KERNEL_PANIC", 0);
        StringBuilder s = new StringBuilder("Kayıtlar " + oldest + " tarihinden beri.\n");
        if (rt.length() > 0) s.append("Beklenmedik yeniden başlama kayıtları:").append(rt).append("\n");
        if (fsck > 0) s.append("Dosya sistemi kontrolü (fsck) kaydı: ").append(fsck).append("\n");
        s.append("Kernel log (LAST_KMSG / panik izi): ").append(kmsg + panic)
         .append("\nSistem çökmesi: ").append(ssCrash).append(" · Watchdog: ").append(wd).append(" · Yeniden başlatma: ").append(restart)
         .append("\nNative çökme (tombstone): ").append(tomb)
         .append("\nUygulama çökmesi: ").append(cnt.getOrDefault("data_app_crash", 0) + cnt.getOrDefault("system_app_crash", 0))
         .append(" · ANR: ").append(cnt.getOrDefault("data_app_anr", 0) + cnt.getOrDefault("system_app_anr", 0))
         .append("\nAçılış sayısı (SYSTEM_BOOT): ").append(cnt.getOrDefault("SYSTEM_BOOT", 0));
        if (kmsg + panic > 0) s.append("\nSon kernel kaydı: ").append(last.getOrDefault("SYSTEM_LAST_KMSG", last.get("KERNEL_PANIC")));
        int serious = badResets + panic + wd + ssCrash;
        St st = serious >= 2 ? St.FAIL : (serious + restart) > 0 || kmsg > 0 || fsck > 0 ? St.WARN : St.OK;
        StringBuilder all = new StringBuilder("\nTüm etiketler: ");
        for (Map.Entry<String, Integer> e : cnt.entrySet()) all.append(e.getKey()).append("=").append(e.getValue()).append("  ");
        return new Result(NAMES[3], st, s.toString() + all, raw);
    }

    /** Samsung sec_debug reset-reason codes found at the end of SYSTEM_LAST_KMSG_* tags. */
    static String[] resetCode(String c) {
        switch (c) {
            case "KP": return new String[]{"KERNEL PANIC (çekirdek çöktü, telefon kendiliğinden yeniden başladı)", "bad"};
            case "WP": return new String[]{"WATCHDOG (WTSR) – sistem dondu, donanım zorla yeniden başlattı", "bad"};
            case "DP": return new String[]{"WATCHDOG – sistem dondu", "bad"};
            case "TP": return new String[]{"AŞIRI ISINMA kapanması", "bad"};
            case "SP": return new String[]{"SMPL – ani güç kesilmesi (pil/konnektör)", "bad"};
            case "MP": return new String[]{"Tuşlarla zorla yeniden başlatma (donduğu için olabilir)", "warn"};
            case "PP": return new String[]{"Güç tuşuyla sıfırlama", "warn"};
            case "RP": return new String[]{"yazılımsal yeniden başlatma (normal olabilir)", "ok"};
            case "BP": return new String[]{"bootloader'a yeniden başlatma", "ok"};
            case "NP": return new String[]{"normal açılış", "ok"};
            default: return new String[]{"bilinmeyen kod", "warn"};
        }
    }

    static Result bootReason(Shell sh) throws Exception {
        String raw = sh.run("for k in ro.boot.bootreason sys.boot.reason sys.boot.reason.last persist.sys.boot.reason "
                + "persist.sys.boot.reason.history ro.boot.reset_reason ro.boot.rst_stat ro.boot.pwron_reason; do echo \"$k=$(getprop $k)\"; done; "
                + "echo ---up; uptime; echo ---cnt; settings get global boot_count; echo ---proc; "
                + "for f in /proc/reset_reason /proc/reset_summary /proc/reset_history /proc/store_lastkmsg /proc/sec_log; do "
                + "[ -r $f ] && { echo \"== $f\"; head -c 1500 $f; echo; }; done", 20);
        String hist = val(raw, "^persist\\.sys\\.boot\\.reason\\.history=(.*)$");
        String last = val(raw, "^sys\\.boot\\.reason\\.last=(.*)$");
        String r = val(raw, "^sys\\.boot\\.reason=(.*)$");
        String cnt = val(raw, "---cnt\\s*\\n(\\S+)");
        String up = val(raw, "---up\\s*\\n(.*)");
        String low = raw.toLowerCase(Locale.ROOT);
        boolean bad = low.matches("(?s).*(kernel_panic|panic|watchdog|kpanic|hw_reset|thermal).*");
        String s = "Son açılış nedeni: " + nz(r) + " · önceki: " + nz(last) + "\nGeçmiş: " + nz(hist)
                + "\nToplam açılış sayısı: " + nz(cnt) + "\nUptime: " + nz(up);
        if (bad) s += "\n⚠ Geçmişte panic/watchdog/thermal izi var";
        return new Result(NAMES[4], bad ? St.WARN : (empty(r) && empty(hist) ? St.NODATA : St.OK), s, raw);
    }

    static Result crashLog(Shell sh) throws Exception {
        String raw = sh.run("logcat -b crash -d -t 400", 25);
        int fatal = count(raw, "FATAL EXCEPTION"), sig = count(raw, "Fatal signal");
        int sys = count(raw, "Process: system_server") + count(raw, ">>> system_server <<<");
        String s = "Crash buffer: Java çökmesi " + fatal + " · native " + sig + " · system_server " + sys;
        St st = sys > 0 ? St.WARN : (fatal + sig) > 10 ? St.WARN : St.OK;
        if (empty(raw)) { st = St.NODATA; s = "Crash buffer boş (yeni açılmış/sıfırlanmış olabilir)"; }
        return new Result(NAMES[5], st, s, raw);
    }

    static int count(String s, String needle) { int c = 0, i = 0; while ((i = s.indexOf(needle, i)) >= 0) { c++; i += needle.length(); } return c; }

    static Result accounts(Shell sh) throws Exception {
        String raw = sh.run("dumpsys account | head -n 80; echo ---frp; getprop ro.frp.pst; settings get secure user_setup_complete", 20);
        Matcher m = Pattern.compile("Account \\{name=([^,]*), type=([^}]*)\\}").matcher(raw);
        Set<String> acc = new LinkedHashSet<>();
        List<String> key = new ArrayList<>();
        while (m.find()) {
            acc.add(m.group(2) + " : " + m.group(1));
            if (m.group(2).equals("com.google")) key.add("Google: " + m.group(1));
            if (m.group(2).equals("com.osp.app.signin")) key.add("Samsung: " + m.group(1));
        }
        boolean google = raw.contains("type=com.google"), samsung = raw.contains("type=com.osp.app.signin");
        String s;
        St st;
        if (acc.isEmpty()) { s = "Telefonda hesap yok. ✔ (FRP riski düşük)"; st = St.OK; }
        else {
            s = acc.size() + " hesap var" + (google ? " · Google" : "") + (samsung ? " · Samsung" : "")
                    + "\n→ Satıcı senin önünde Ayarlar > Hesaplar'dan çıkış yapsın, sonra sıfırlasın."
                    + (key.isEmpty() ? "" : "\n" + String.join("\n", key));
            st = google || samsung ? St.WARN : St.OK;
        }
        return new Result(NAMES[6], st, s, raw);
    }

    static Result mdm(Shell sh) throws Exception {
        String raw = sh.run("dumpsys device_policy | head -n 120; echo ---kg; getprop knox.kg.state; "
                + "pm list packages | grep -iE 'kgclient|knoxguard|mdm|airwatch|intune|mobileiron|soti|maas360|kiosk'", 25);
        String kg = val(raw, "---kg\\s*\\n(.*)");
        boolean owner = raw.matches("(?s).*Device Owner:.*") && !raw.matches("(?s).*Device Owner:\\s*\\n\\s*(null|none).*");
        String ownerLine = val(raw, "(?i)(Device Owner[^\\n]*\\n[^\\n]*)");
        boolean profile = raw.contains("Profile Owner");
        List<String> bad = new ArrayList<>();
        if (owner) bad.add("Cihaz yöneticisi (Device Owner) var → kurumsal/şirket telefonu olabilir");
        if (profile) bad.add("İş profili (Profile Owner) var");
        if (!empty(kg) && kg.matches("(?i).*(active|locked|block).*")) bad.add("KnoxGuard durumu: " + kg + " → taksit/finans kilidi riski");
        String s = "KnoxGuard: " + nz(kg) + (owner && ownerLine != null ? "\n" + ownerLine : "");
        if (bad.isEmpty()) return new Result(NAMES[7], St.OK, s + "\nKurumsal yönetim izi yok.", raw);
        return new Result(NAMES[7], St.FAIL, s + "\n✖ " + String.join("\n✖ ", bad), raw);
    }

    static Result display(Shell sh) throws Exception {
        String raw = sh.run("cd /sys/class/lcd/panel 2>/dev/null && for f in lcd_type window_type manufacture_code manufacture_date cell_id "
                + "panel_id octa_id SVC_OCTA SVC_OCTA_CHIPID; do [ -r $f ] && echo \"$f=$(cat $f 2>/dev/null)\"; done; echo ---dpy; "
                + "dumpsys display | grep -E 'DisplayDeviceInfo|mBaseDisplayInfo' | head -n 4; echo ---sf; dumpsys SurfaceFlinger --display-id 2>/dev/null | head -n 5", 20);
        StringBuilder s = new StringBuilder();
        for (String k : new String[]{"lcd_type", "window_type", "manufacture_code", "manufacture_date", "cell_id", "octa_id", "SVC_OCTA"}) {
            String v = val(raw, "^" + k + "=(.*)$");
            if (!empty(v)) s.append(k).append(": ").append(v).append("\n");
        }
        if (s.length() == 0) s.append("Panel kimliği okunamadı (Android izin vermiyor).\n");
        s.append("Ekran değişimi için en iyi ipucu: ekran altı parmak izinin hızı + gri/beyaz ekranda ton farkı (#0# testi).");
        return new Result(NAMES[8], St.INFO, s.toString(), raw);
    }

    static Result camera(Shell sh) throws Exception {
        String raw = sh.run("dumpsys media.camera | grep -iE 'Number of camera|Camera ID|Facing|Device [0-9]+ is|Error' | head -n 40; echo ---fw; "
                + "for f in /sys/class/camera/rear/rear_camfw /sys/class/camera/rear/rear_camfw_full /sys/class/camera/rear/rear2_camfw "
                + "/sys/class/camera/rear/rear3_camfw /sys/class/camera/front/front_camfw /sys/class/camera/front/front_camfw_full "
                + "/sys/class/camera/rear/rear_sensorid /sys/class/camera/front/front_sensorid; do [ -r $f ] && echo \"$(basename $f)=$(cat $f 2>/dev/null)\"; done", 25);
        String n = val(raw, "(?i)Number of camera devices:\\s*(\\d+)");
        StringBuilder s = new StringBuilder("Kamera sayısı: " + nz(n));
        Matcher m = Pattern.compile("^(\\w*camfw\\w*|\\w*sensorid)=(.*)$", Pattern.MULTILINE).matcher(raw);
        while (m.find()) s.append("\n").append(m.group(1)).append(": ").append(m.group(2));
        boolean mismatch = false;
        Matcher fw = Pattern.compile("^\\w*camfw=(\\S+)\\s+(\\S+)\\s*$", Pattern.MULTILINE).matcher(raw);
        while (fw.find()) if (!fw.group(1).equals(fw.group(2)) || fw.group(1).toUpperCase(Locale.ROOT).contains("NULL")) mismatch = true;
        if (mismatch) s.append("\n⚠ Kamera modülü firmware'i telefondakiyle eşleşmiyor → kamera değişmiş olabilir");
        s.append("\nℹ camfw satırındaki iki değer aynıysa modül uyumlu görünüyor. Yine de fotoğraf çekip odaklamayı dene.");
        St st = empty(n) ? St.NODATA : mismatch ? St.WARN : Integer.parseInt(n) >= 4 ? St.OK : St.WARN;
        return new Result(NAMES[9], st, s.toString(), raw);
    }

    static Result biometric(Shell sh) throws Exception {
        String raw = sh.run("dumpsys fingerprint | head -n 40; echo ---bio; dumpsys biometric | grep -iE 'sensor|strength|modality|id' | head -n 20", 20);
        boolean has = raw.toLowerCase(Locale.ROOT).contains("fingerprint") || raw.contains("prints");
        String enrolled = val(raw, "(?i)\"count\":\\s*(\\d+)");
        String acc = val(raw, "\"accept\":(\\d+)"), rej = val(raw, "\"reject\":(\\d+)"), deaths = val(raw, "HAL deaths since last reboot:\\s*(\\d+)");
        String s = has ? "Parmak izi servisi var" + (enrolled != null ? " · kayıtlı parmak: " + enrolled : "") : "Parmak izi servisi okunamadı";
        St st = has ? St.INFO : St.NODATA;
        if (acc != null && rej != null) {
            int a = Integer.parseInt(acc), r = Integer.parseInt(rej);
            s += "\nGeçmiş: " + a + " başarılı / " + r + " ret";
            if (a + r >= 20) {
                int pct = r * 100 / (a + r);
                s += " (%" + pct + " ret)";
                if (pct > 35) { st = St.WARN; s += " ⚠ yüksek ret oranı → sensör/ekran sorunu olabilir"; } else st = St.OK;
            }
        }
        if (deaths != null && !"0".equals(deaths)) { st = St.WARN; s += "\n⚠ Parmak izi HAL çökmesi: " + deaths; }
        s += "\n→ Elle test: parmak izi ekle, 5 kez kilit aç. Yavaşsa/tutmuyorsa ekran değişmiş olabilir.";
        return new Result(NAMES[10], st, s, raw);
    }

    static Result sensors(Shell sh) throws Exception {
        String raw = sh.run("dumpsys sensorservice | head -n 150", 20);
        String total = val(raw, "(?i)Total (\\d+) h/w sensors");
        int lines = count(raw, "| type=") + count(raw, "| android.sensor");
        String n = total != null ? total : String.valueOf(lines);
        String s = "Donanım sensörü: " + n;
        String low = raw.toLowerCase(Locale.ROOT);
        String[][] ks = {{"accel", "İvme"}, {"gyro", "Jiroskop"}, {"proximity", "Yakınlık"}, {"light", "Işık"}, {"magnet", "Pusula"},
                {"pressure", "Barometre"}, {"hall", "Kapak (Hall)"}};
        for (int j = 0; j < ks.length; j++) {
            if (low.contains(ks[j][0])) s += " · " + ks[j][1];
            else if (j < 5) s += " · ✖" + ks[j][1];
        }
        return new Result(NAMES[11], raw.trim().isEmpty() ? St.NODATA : St.INFO, s, raw);
    }

    static Result storage(Shell sh) throws Exception {
        String raw = sh.run("df -h /data | tail -n 1; echo ---ds; dumpsys diskstats | head -n 12; echo ---life; "
                + "for f in $(ls -d /sys/devices/platform/*/health_descriptor 2>/dev/null) /sys/block/sda/device; do "
                + "for x in life_time_estimation_a life_time_estimation_b eol_info pre_eol_info; do [ -r $f/$x ] && echo \"$x=$(cat $f/$x)\"; done; done", 20);
        String df = val(raw, "^(/\\S+\\s+.*)$");
        String la = val(raw, "life_time_estimation_a=(.*)"), lb = val(raw, "life_time_estimation_b=(.*)"), eol = val(raw, "pre_eol_info=(.*)");
        String s = "/data: " + nz(df);
        St st = St.INFO;
        if (!empty(la) || !empty(lb)) { s += "\nUFS ömür tahmini A/B: " + nz(la) + "/" + nz(lb) + " (0x01 = %0-10 aşınma) · EOL: " + nz(eol); st = St.OK; }
        else s += "\nUFS ömür bilgisi okunamadı.";
        return new Result(NAMES[12], st, s, raw);
    }

    static Result thermal(Shell sh) throws Exception {
        String raw = sh.run("dumpsys thermalservice | head -n 60", 20);
        String status = val(raw, "(?i)Thermal Status:\\s*(\\d+)");
        String s = "Isıl durum: " + nz(status) + " (0 = normal)";
        St st = empty(status) ? St.NODATA : "0".equals(status) ? St.OK : St.WARN;
        Matcher m = Pattern.compile("mValue=([0-9.]+), mType=\\d+, mName=(\\w+)").matcher(raw);
        int i = 0;
        while (m.find() && i++ < 6) s += "\n" + m.group(2) + ": " + m.group(1) + "°C";
        return new Result(NAMES[13], st, s, raw);
    }

    static Result radio(Shell sh) throws Exception {
        String raw = sh.run("dumpsys telephony.registry | grep -E 'mServiceState|mSignalStrength|mDataConnectionState' | head -n 6; echo ---sim; "
                + "getprop gsm.sim.state; getprop gsm.operator.alpha; getprop gsm.network.type; echo ---wifi; dumpsys wifi | grep -m1 -E 'Wi-Fi is'; "
                + "echo ---bt; settings get global bluetooth_on; echo ---nfc; dumpsys nfc | grep -m2 -iE 'mState|enabled'", 25);
        String sim = val(raw, "---sim\\s*\\n(.*)"), op = val(raw, "---sim\\s*\\n.*\\n(.*)"), net = val(raw, "---sim\\s*\\n.*\\n.*\\n(.*)");
        String wifi = val(raw, "(Wi-Fi is \\w+)"), bt = val(raw, "---bt\\s*\\n(.*)"), nfc = val(raw, "---nfc\\s*\\n(.*)");
        String s = "SIM: " + nz(sim) + " · Operatör: " + nz(op) + " · Ağ: " + nz(net) + "\n" + nz(wifi) + " · BT açık: " + nz(bt) + "\nNFC: " + nz(nfc)
                + "\n→ Elle: arama yap, mobil veri aç, BT kulaklık/NFC dene.";
        return new Result(NAMES[14], St.INFO, s, raw);
    }
}
