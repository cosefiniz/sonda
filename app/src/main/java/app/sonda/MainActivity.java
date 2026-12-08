package app.sonda;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

import io.github.muntashirakon.adb.AdbStream;
import io.github.muntashirakon.adb.android.AdbMdns;

public class MainActivity extends Activity {
    // palette
    static final int BG = 0xFF0F1115, SURF = 0xFF1A1D23, SURF2 = 0xFF262A33, TXT = 0xFFECEFF4, MUTED = 0xFF9AA3B2,
            ACCENT = 0xFF4F8CFF, GREEN = 0xFF2FBF71, YELLOW = 0xFFF0A93B, RED = 0xFFEF5350, BLUE = 0xFF5C9DFF, GREY = 0xFF6B7280;

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final ExecutorService readers = Executors.newCachedThreadPool();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private EditText addr, code, connPort;
    private volatile String foundHost;
    private volatile int foundPairPort = -1;
    /** true while the address box only holds what discovery filled in (pairing ports change every time). */
    private volatile boolean addrAuto = true;
    private TextView status, pill, connectedLine;
    private LinearLayout list, connectBody, connectedRow, summary, reportRow;
    private ProgressBar progress;
    private Button runBtn;
    private final List<Checks.Result> results = new ArrayList<>();
    private SharedPreferences prefs;
    private volatile boolean connected, busy;
    private String deviceName = "";
    private volatile Catalog catalog;
    private volatile String catalogLine = "";
    private volatile List<Catalog.Profile> matched = new ArrayList<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        prefs = getSharedPreferences("p", MODE_PRIVATE);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        // nothing here is a login: keep autofill services (e.g. Samsung Pass) from offering to save the pairing code
        sv.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        getWindow().getDecorView().setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        LinearLayout root = vbox();
        root.setPadding(dp(16), dp(20), dp(16), dp(48));
        sv.addView(root);
        setContentView(sv);

        // ---- header
        LinearLayout head = hbox();
        LinearLayout titles = vbox();
        titles.addView(text("Sonda", 28, TXT, true));
        titles.addView(text("2. el telefon ekspertizi · kablosuz ADB", 13, MUTED, false));
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        pill = text("Bağlı değil", 12, TXT, true);
        pill.setPadding(dp(12), dp(6), dp(12), dp(6));
        pill.setBackground(round(GREY, 99));
        head.addView(pill);
        root.addView(head);
        space(root, 16);

        // ---- step 1: connect
        LinearLayout c1 = card(root);
        c1.addView(stepTitle("1", "Bağlan"));
        connectBody = vbox();
        c1.addView(connectBody);
        guideRow(connectBody, "1", "Test edilecek telefonu aynı Wi-Fi'a ya da senin hotspot'una bağla.");
        guideRow(connectBody, "2", "Onda aç: Geliştirici seçenekleri → Kablosuz hata ayıklama → Eşleme kodu ile cihaz eşle.");
        guideRow(connectBody, "3", "Ekranda çıkan 6 haneli kodu aşağı yaz. Gerisi otomatik.");
        space(connectBody, 14);

        // big OTP-style code box: pairing starts by itself on the 6th digit
        TextView codeLabel = text("EŞLEME KODU", 11, MUTED, true);
        codeLabel.setLetterSpacing(0.12f);
        codeLabel.setGravity(Gravity.CENTER);
        connectBody.addView(codeLabel, new LinearLayout.LayoutParams(-1, -2));
        space(connectBody, 6);
        code = new EditText(this);
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        code.setFilters(new android.text.InputFilter[]{ new android.text.InputFilter.LengthFilter(6) });
        code.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        code.setTextSize(34);
        code.setLetterSpacing(0.55f);
        code.setGravity(Gravity.CENTER);
        code.setTextColor(TXT);
        code.setHint("······");
        code.setHintTextColor(0xFF4A5060);
        code.setSingleLine(true);
        code.setBackground(outlined(SURF2, ACCENT, 16));
        code.setPadding(dp(12), dp(14), dp(12), dp(14));
        code.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) { if (s.length() == 6 && !busy) pairAndConnect(); }
        });
        // a one-time pairing code, not a password: keep Samsung Pass / Google autofill from offering to save it
        code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        connectBody.addView(code, new LinearLayout.LayoutParams(-1, -2));
        space(connectBody, 14);

        // address exactly as the other phone shows it, e.g. 192.168.1.5:37115 — optional
        LinearLayout ar = hbox();
        connectBody.addView(ar);
        addr = field(ar, "IP adresi ve port  ·  isteğe bağlı", "Boş bırak, otomatik bulunur",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, "", new LinearLayout.LayoutParams(0, -2, 1));
        addr.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) { addrAuto = s.toString().trim().isEmpty(); }
        });
        space(ar, 8);
        Button find = button("Bul", SURF2, TXT);
        find.setTextSize(14);
        find.setOnClickListener(v -> discover());
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(dp(72), dp(48));
        flp.gravity = Gravity.BOTTOM;
        ar.addView(find, flp);
        TextView addrHint = text("Karşı ekranda kodun altında “192.168.1.5:37115” gibi yazar; aynen yazabilirsin.", 11, MUTED, false);
        addrHint.setPadding(dp(2), dp(6), 0, 0);
        connectBody.addView(addrHint);
        space(connectBody, 14);

        Button go = button("Eşleştir ve bağlan", ACCENT, Color.WHITE);
        go.setTextSize(16);
        go.setOnClickListener(v -> pairAndConnect());
        connectBody.addView(go, new LinearLayout.LayoutParams(-1, dp(54)));

        // advanced: already paired / fixed connection port
        TextView advToggle = text("Gelişmiş  ▾", 13, BLUE, true);
        advToggle.setPadding(0, dp(14), 0, dp(4));
        connectBody.addView(advToggle);
        LinearLayout adv = vbox();
        adv.setVisibility(View.GONE);
        connectBody.addView(adv);
        advToggle.setOnClickListener(v -> {
            boolean open = adv.getVisibility() != View.VISIBLE;
            adv.setVisibility(open ? View.VISIBLE : View.GONE);
            advToggle.setText(open ? "Gelişmiş  ▴" : "Gelişmiş  ▾");
        });
        connPort = field(adv, "Bağlantı portu", "Kablosuz hata ayıklama ana ekranındaki IP:port'un portu",
                InputType.TYPE_CLASS_NUMBER, "", null);
        space(adv, 10);
        Button onlyConnect = button("Daha önce eşleştirildi → sadece bağlan", SURF2, TXT);
        onlyConnect.setTextSize(14);
        onlyConnect.setOnClickListener(v -> { code.setText(""); pairAndConnect(); });
        adv.addView(onlyConnect, new LinearLayout.LayoutParams(-1, dp(46)));

        connectedRow = hbox();
        connectedRow.setVisibility(View.GONE);
        connectedLine = text("", 14, TXT, false);
        connectedRow.addView(connectedLine, new LinearLayout.LayoutParams(0, -2, 1));
        TextView change = text("Değiştir", 13, BLUE, true);
        change.setPadding(dp(8), dp(6), 0, dp(6));
        change.setOnClickListener(v -> showConnectForm(true));
        connectedRow.addView(change);
        c1.addView(connectedRow);

        // ---- step 2: test
        space(root, 12);
        LinearLayout c2 = card(root);
        c2.addView(stepTitle("2", "Test et"));
        runBtn = button("▶  Testleri başlat", GREEN, Color.WHITE);
        runBtn.setTextSize(17);
        runBtn.setOnClickListener(v -> runAll());
        c2.addView(runBtn, new LinearLayout.LayoutParams(-1, dp(56)));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(GREEN));
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(6));
        plp.topMargin = dp(10);
        c2.addView(progress, plp);
        status = text("Önce 1. adımda bağlan.", 13, MUTED, false);
        status.setTextIsSelectable(true);
        status.setPadding(0, dp(10), 0, 0);
        c2.addView(status);
        space(c2, 10);
        TextView extra = text("Hızlı araçlar (karşı telefonda açılır)", 12, MUTED, false);
        c2.addView(extra);
        space(c2, 6);
        LinearLayout tools = hbox();
        c2.addView(tools);
        tool(tools, "Titreşim", "cmd vibrator_manager synced -f oneshot 1500");
        space(tools, 8);
        Button menu = button("Test menüsü", SURF2, TXT);
        menu.setTextSize(13);
        menu.setOnClickListener(v -> testMenus());
        tools.addView(menu, new LinearLayout.LayoutParams(0, dp(44), 1));
        space(tools, 8);
        tool(tools, "Tanılama", "T(){ o=$(am start \"$@\" 2>&1); case \"$o\" in *Error*|*xception*|*Denial*) return 1;; esac; return 0; }; "
                + "if T -n com.samsung.android.voc/.LauncherActivity; then echo MEMBERS; else echo NONE; fi");
        space(c2, 8);
        Button imeiBtn = button("IMEI al → e-Devlet'te sorgula", SURF2, TXT);
        imeiBtn.setTextSize(13);
        imeiBtn.setOnClickListener(v -> imeiCheck());
        c2.addView(imeiBtn, new LinearLayout.LayoutParams(-1, dp(44)));
        TextView hint = text("Test menüsü: karşı telefonun markasına göre gizli donanım test menüleri (Samsung *#0#, Xiaomi CIT, Pixel Diagnostics…). "
                + "Tanılama: Samsung Members'ın otomatik telefon tanılaması (20+ donanım testini sırayla yaptırır). "
                + "IMEI: karşı telefonun IMEI'sini okur, panoya kopyalar ve bu telefonda e-Devlet IMEI sorgulamayı açar.", 11, MUTED, false);
        hint.setPadding(0, dp(6), 0, 0);
        c2.addView(hint);

        // ---- results
        summary = hbox();
        summary.setVisibility(View.GONE);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = dp(16);
        root.addView(summary, slp);
        list = vbox();
        root.addView(list);
        reportRow = hbox();
        reportRow.setVisibility(View.GONE);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = dp(12);
        root.addView(reportRow, rlp);
        Button share = button("Raporu paylaş", SURF2, TXT);
        share.setOnClickListener(v -> share());
        reportRow.addView(share, new LinearLayout.LayoutParams(0, dp(48), 1));
        space(reportRow, 10);
        Button cp = button("Kopyala", SURF2, TXT);
        cp.setOnClickListener(v -> copy());
        reportRow.addView(cp, new LinearLayout.LayoutParams(0, dp(48), 1));

        // ---- step 3: manual checklist
        space(root, 16);
        LinearLayout c3 = card(root);
        c3.addView(stepTitle("3", "Elle kontrol"));
        String[] manual = {
                "*#06# IMEI = kutudaki = e-Devlet'te kayıtlı",
                "Satıcı Samsung + Google hesabından çıktı, Telefonumu Bul kapalı",
                "*#0#: Red/Green/Blue/Black/Gray ekran (ölü piksel, yanık, yeşil çizgi)",
                "*#0#: Touch, Receiver, Speaker, Vibration, Sensor",
                "Ön + arka kameralar, odaklama, flaş",
                "Parmak izi ekle, 5 kez kilit aç (yavaşsa ekran değişmiş olabilir)",
                "Kasa: arka cam/çerçeve boşluk, yapışkan, vida izi",
                "SIM ile arama, 4G/5G, Wi-Fi, BT, NFC",
                "Hızlı şarj ve kablosuz şarj",
                "Bitince: karşı telefonda Kablosuz hata ayıklamayı KAPAT"};
        for (String m : manual) {
            CheckBox cb = new CheckBox(this);
            cb.setText(m);
            cb.setTextColor(TXT);
            cb.setTextSize(14);
            cb.setButtonTintList(ColorStateList.valueOf(GREEN));
            cb.setPadding(dp(4), dp(6), 0, dp(6));
            c3.addView(cb);
        }

        bg.submit(() -> { try { AdbManager.get(this); } catch (Throwable t) { setStatus("Anahtar hatası: " + t); } });
        bg.submit(this::loadCatalog);
    }

    // ------------------------------------------------------------------ connection flow
    private void discover() {
        hideKeyboard();
        setStatus("Kablosuz hata ayıklama aranıyor… (karşıda eşleme kodu penceresi açık olsun)");
        readers.submit(() -> mdns(AdbMdns.SERVICE_TYPE_TLS_PAIRING, true, "Eşleştirme", 15));
        readers.submit(() -> mdns(AdbMdns.SERVICE_TYPE_TLS_CONNECT, false, "Bağlantı", 15));
    }

    /** "192.168.1.5:37115" or "[fe80::1]:37115" → host part. A bare IPv4/IPv6 host is returned as-is. */
    static String hostOf(String a) {
        a = a == null ? "" : a.trim().replace(" ", "");
        if (a.startsWith("[")) { int e = a.indexOf(']'); return e > 0 ? a.substring(1, e) : a.substring(1); }
        int i = a.lastIndexOf(':');
        return i > 0 && a.indexOf(':') == i ? a.substring(0, i) : a;   // more than one ':' = bare IPv6
    }

    /** "192.168.1.5:37115" / "[fe80::1]:37115" → 37115, or -1 when there is no port. */
    static int portOf(String a) {
        a = a == null ? "" : a.trim().replace(" ", "");
        int i = a.lastIndexOf(':');
        if (a.startsWith("[")) { if (i < a.indexOf(']')) return -1; }
        else if (i <= 0 || a.indexOf(':') != i) return -1;
        try { return Integer.parseInt(a.substring(i + 1)); } catch (NumberFormatException e) { return -1; }
    }

    /** Sets the address box from discovery without marking it as typed by the user. */
    private void setAddrAuto(String s) { addrAuto = true; addr.setText(s); addrAuto = true; }

    /** Looks for the service on the network; fills the address (pairing) or connection port. Returns the port or -1. */
    private int mdns(String type, boolean pairing, String label, int sec) {
        CountDownLatch l = new CountDownLatch(1);
        final int[] found = {-1};
        AdbMdns m = null;
        try {
            m = new AdbMdns(this, type, (host, port) -> {
                if (port <= 0 || found[0] > 0) return;
                String hs = String.valueOf(host);
                if (hs.contains("/")) hs = hs.substring(hs.lastIndexOf('/') + 1);
                final String fh = hs;
                found[0] = port;
                boolean hostOk = !fh.isEmpty() && !fh.equals("null");
                if (hostOk) foundHost = fh;
                if (pairing) foundPairPort = port;
                ui.post(() -> {
                    String shown = fh.contains(":") ? "[" + fh + "]" : fh;
                    if (pairing && hostOk && addrAuto) setAddrAuto(shown + ":" + port);
                    else if (!pairing) {
                        connPort.setText(String.valueOf(port));
                        if (hostOk && addr.getText().toString().trim().isEmpty()) setAddrAuto(shown);
                    }
                    status.setText(label + " bulundu: " + fh + ":" + port);
                });
                l.countDown();
            });
            m.start();
            if (!l.await(sec, TimeUnit.SECONDS)) setStatus(label + " portu bulunamadı — karşı telefondaki ekrandan elle yaz.");
        } catch (Throwable t) {
            setStatus(label + " arama hatası: " + t.getMessage());
        } finally { try { if (m != null) m.stop(); } catch (Throwable ignored) {} }
        return found[0];
    }

    private void pairAndConnect() {
        hideKeyboard();
        try { android.view.autofill.AutofillManager af = getSystemService(android.view.autofill.AutofillManager.class);
              if (af != null) af.cancel(); } catch (Throwable ignored) {}   // no "save password?" prompt for the code
        // an auto-filled address holds a pairing port from an earlier dialog: rediscover instead of reusing it
        String a = addrAuto ? "" : addr.getText().toString(), c = code.getText().toString().trim();
        int cp0 = num(connPort);
        if (busy) return;
        busy = true;
        bg.submit(() -> {
            try {
                String h = hostOf(a);
                if (!h.isEmpty()) foundHost = h;
                if (!c.isEmpty()) {
                    if (c.length() < 6) { setStatus("Eşleme kodu 6 haneli olmalı."); return; }
                    int pp = portOf(a);
                    if (h.isEmpty() || pp <= 0) {
                        setStatus("Karşı telefonun adresi aranıyor… (eşleme kodu penceresi açık kalsın)");
                        foundPairPort = -1;
                        foundHost = null;
                        if (mdns(AdbMdns.SERVICE_TYPE_TLS_PAIRING, true, "Eşleştirme", 12) <= 0 || foundHost == null) {
                            setStatus("Adres otomatik bulunamadı. Karşı ekranda kodun altında yazan IP:port'u adres kutusuna yaz ve tekrar dene.");
                            return;
                        }
                        h = foundHost; pp = foundPairPort;
                    }
                    prefs.edit().putString("ip", h).apply();
                    setStatus("Eşleştiriliyor " + h + ":" + pp + " …");
                    boolean ok;
                    try { ok = AdbManager.get(this).pair(h, pp, c); }
                    catch (Throwable t) { setStatus("✖ Eşleştirme hatası: " + t.getMessage() + "\nKod yenilendiyse yeni kodu gir."); return; }
                    if (!ok) { setStatus("✖ Eşleştirme başarısız. Kod/port doğru mu, pencere hâlâ açık mı?"); return; }
                    setStatus("✔ Eşleştirildi. Bağlantı portu aranıyor…");
                }
                int cp = cp0;
                if (cp <= 0) cp = mdns(AdbMdns.SERVICE_TYPE_TLS_CONNECT, false, "Bağlantı", 10);
                if (cp <= 0) { setStatus("Bağlantı portu bulunamadı. Gelişmiş → Bağlantı portu'na karşı telefonun Kablosuz hata ayıklama ekranındaki portu yaz."); return; }
                String host = foundHost != null ? foundHost : prefs.getString("ip", "");
                if (host.isEmpty()) { setStatus("Karşı telefonun IP adresi gerekli."); return; }
                if (connectSync(host, cp)) runAllSync();
            } finally { busy = false; }
        });
    }

    private boolean connectSync() {
        final String[] h = new String[1];
        final int[] p = new int[1];
        CountDownLatch l = new CountDownLatch(1);
        ui.post(() -> { h[0] = hostOf(addr.getText().toString()); p[0] = num(connPort); l.countDown(); });
        try { l.await(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        if ((h[0] == null || h[0].isEmpty()) && foundHost != null) h[0] = foundHost;
        if (h[0] == null || h[0].isEmpty()) h[0] = prefs.getString("ip", "");
        if (p[0] <= 0) p[0] = mdns(AdbMdns.SERVICE_TYPE_TLS_CONNECT, false, "Bağlantı", 8);
        if (h[0].isEmpty() || p[0] <= 0) { setStatus("Önce 1. adımda bağlan (eşleme kodunu gir)."); return false; }
        return connectSync(h[0], p[0]);
    }

    private boolean connectSync(String h, int cp) {
        prefs.edit().putString("ip", h).apply();
        setStatus("Bağlanılıyor " + h + ":" + cp + " …");
        try {
            AdbManager m = AdbManager.get(this);
            try { m.disconnect(); } catch (Throwable ignored) {}
            boolean ok = m.connect(h, cp);
            connected = ok;
            if (ok) {
                String model = sh("getprop ro.product.model", 10).trim().split("\n")[0].trim();
                if (model.startsWith("[")) model = "";   // only a timeout marker came back
                String nice = Checks.friendly(model);
                deviceName = nice.isEmpty() ? model : nice + " (" + model + ")";
                ui.post(() -> {
                    pill.setText("● Bağlı");
                    pill.setBackground(round(GREEN, 99));
                    connectedLine.setText("✔ " + deviceName + "\n" + h + ":" + cp);
                    showConnectForm(false);
                });
                setStatus("Bağlandı: " + deviceName);
            } else setStatus("✖ Bağlanamadı. Önce eşleştir; bağlantı portu doğru mu?");
            return ok;
        } catch (Throwable t) {
            connected = false;
            setStatus("✖ Bağlantı hatası: " + t.getMessage() + "\nEşleştirme gerekiyorsa kodu gir.");
            return false;
        }
    }

    private void showConnectForm(boolean show) {
        connectBody.setVisibility(show ? View.VISIBLE : View.GONE);
        connectedRow.setVisibility(show ? View.GONE : View.VISIBLE);
    }

    /** Runs one shell command on the target and returns its output (stdout+stderr), cut at the timeout. */
    String sh(String cmd, int timeoutSec) throws Exception {
        return AdbShell.run(AdbManager.get(this), cmd, timeoutSec, readers);
    }

    // ------------------------------------------------------------------ device catalog

    private void loadCatalog() {
        try {
            Map<String, String> files = new TreeMap<>();
            String[] names = getAssets().list("catalog");
            if (names != null) for (String n : names) {
                if (!n.endsWith(".json")) continue;
                try (InputStream in = getAssets().open("catalog/" + n)) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192]; int r;
                    while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
                    files.put(n, new String(b.toByteArray(), StandardCharsets.UTF_8));
                }
            }
            catalog = Catalog.load(files);
        } catch (Throwable t) {
            catalog = null;
            setStatus("Katalog yüklenemedi: " + t.getMessage());
        }
    }

    /** Fingerprints the connected phone and picks its catalog profiles. Returns the getprop map. */
    private Map<String, String> matchProfiles() throws Exception {
        Map<String, String> props = Catalog.props(sh("getprop", 15));
        Catalog c = catalog;
        matched = c == null ? new ArrayList<>() : c.match(props);
        return props;
    }

    private void testMenus() {
        bg.submit(() -> {
            if (!connected && !connectSync()) return;
            try {
                if (matched.isEmpty()) matchProfiles();
                List<Catalog.Tool> tl = new ArrayList<>();
                for (Catalog.Profile p : matched) tl.addAll(p.tools);
                if (tl.isEmpty()) { setStatus("Bu marka için katalogda kayıtlı test menüsü yok. Ayarlar'da 'tanılama' ya da 'cihaz bakımı' ara."); return; }
                if (tl.size() == 1) { runTool(tl.get(0)); return; }
                String[] items = new String[tl.size()];
                for (int i = 0; i < items.length; i++) items[i] = tl.get(i).label + (tl.get(i).dial.isEmpty() ? "" : "  ·  " + tl.get(i).dial);
                ui.post(() -> new android.app.AlertDialog.Builder(this)
                        .setTitle("Karşı telefonda aç")
                        .setItems(items, (d, w) -> bg.submit(() -> runTool(tl.get(w))))
                        .setNegativeButton("Vazgeç", null)
                        .show());
            } catch (Throwable t) { setStatus("Hata: " + t.getMessage()); }
        });
    }

    /** Opens a catalog tool on the target: its activities in order, else the dialer with its code typed in. */
    private void runTool(Catalog.Tool t) {
        StringBuilder c = new StringBuilder("T(){ o=$(am start \"$@\" 2>&1); case \"$o\" in *Error*|*xception*|*Denial*) return 1;; esac; return 0; }; ");
        String sep = "if";
        for (String a : t.activities) { c.append(sep).append(" T -n ").append(a).append("; then echo OK_MENU; "); sep = "elif"; }
        String dialCmd = t.dial.isEmpty() ? "echo NONE" :
                "am start -a android.intent.action.DIAL -d 'tel:" + t.dial.replace("#", "%23") + "' >/dev/null 2>&1; echo DIAL";
        if (t.activities.isEmpty()) c.append(dialCmd);
        else c.append("else ").append(dialCmd).append("; fi");
        try {
            String o = sh(c.toString(), 15);
            String info = t.hint.isEmpty() ? "" : "\n" + t.hint;
            if (o.contains("OK_MENU")) setStatus(t.label + " karşı telefonda açıldı." + info);
            else if (o.contains("DIAL")) setStatus(t.label + ": karşı telefonda çeviriciye " + t.dial + " yazıldı. Kendiliğinden açılmazsa arama tuşuna bas "
                    + "ya da kodu elle tuşla. 'Geçersiz' derse bu yazılımda kod kapalıdır." + info);
            else setStatus(t.label + " bu telefonda açılamadı.");
        } catch (Throwable e) { setStatus("Hata: " + e.getMessage()); }
    }

    private void action(String cmd) {
        bg.submit(() -> {
            if (!connected && !connectSync()) return;
            try {
                String o = sh(cmd, 15);
                if (o.contains("OK_MENU")) setStatus("Test menüsü karşı telefonda açıldı.");
                else if (o.contains("DIAL")) setStatus("Test menüsü doğrudan açılamadı; karşı telefonda çevirici *#0# ile açıldı. "
                        + "Sondaki #'i silip tekrar # bas. 'Geçersiz' derse bu telefonda kod kapalıdır (bazı yazılımlarda olur): Tanılama butonunu kullan.");
                else if (o.contains("OK_DIAG")) setStatus("Samsung Members tanılama açıldı: 'Testleri başlat' / 'Tümünü test et'e bas.");
                else if (o.contains("MEMBERS")) setStatus("Samsung Members açıldı. Orada: Destek (alt menü) → Telefon tanılama → Tümünü test et.");
                else if (o.contains("NONE")) setStatus("Samsung Members bu telefonda yok. Ayarlar → Pil ve cihaz bakımı → Tanılama'yı dene.");
                else setStatus("Komut karşı telefona gönderildi.");
            } catch (Throwable t) { setStatus("Hata: " + t.getMessage()); }
        });
    }

    static final String EDEVLET_IMEI = "https://www.turkiye.gov.tr/imei-sorgulama";

    private void imeiCheck() {
        setStatus("IMEI okunuyor…");
        bg.submit(() -> {
            if (!connected && !connectSync()) return;
            try {
                String o = sh("for a in '4 i32 0' '4 i32 1' '1'; do service call iphonesubinfo $a s16 com.android.shell; echo ---; done", 15);
                List<String> imeis = new ArrayList<>();
                for (String block : o.split("---")) {
                    StringBuilder d = new StringBuilder();
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("'([^']*)'").matcher(block);
                    while (m.find()) d.append(m.group(1).replaceAll("[^0-9]", ""));
                    String s = d.toString();
                    if (luhn(s) && !imeis.contains(s)) imeis.add(s);
                }
                if (imeis.isEmpty()) {
                    setStatus("IMEI okunamadı. Karşı telefonda *#06# tuşla, IMEI'yi oradan al. e-Devlet sayfası yine de açılıyor.");
                } else {
                    String first = imeis.get(0);
                    ui.post(() -> ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                            .setPrimaryClip(ClipData.newPlainText("IMEI", first)));
                    StringBuilder msg = new StringBuilder();
                    for (int i = 0; i < imeis.size(); i++) msg.append("IMEI").append(i + 1).append(": ").append(imeis.get(i)).append('\n');
                    msg.append("IMEI1 panoya kopyalandı → e-Devlet'te kutuya yapıştır. ")
                       .append("Ayrıca karşı telefonda *#06# ile ve kutu/fatura üzerindeki IMEI ile aynı mı bak. ")
                       .append("Sonuçta 'kayıtlı' değil, 'kayıp/çalıntı' veya 'kaçak' görürsen ALMA.");
                    setStatus(msg.toString());
                }
                ui.post(() -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(EDEVLET_IMEI))); }
                    catch (Throwable t) { toast("Tarayıcı açılamadı: " + EDEVLET_IMEI); }
                });
            } catch (Throwable t) { setStatus("Hata: " + t.getMessage()); }
        });
    }

    static boolean luhn(String d) {
        if (d.length() != 15) return false;
        int sum = 0;
        for (int i = 0; i < 15; i++) {
            int x = d.charAt(14 - i) - '0';
            if (i % 2 == 1) { x *= 2; if (x > 9) x -= 9; }
            sum += x;
        }
        return sum % 10 == 0 && !d.matches("0+");
    }

    private void runAll() { hideKeyboard(); bg.submit(() -> { if (!connected && !connectSync()) return; runAllSync(); }); }

    private void runAllSync() {
        List<Checks.Check> all = Checks.all();
        ui.post(() -> {
            list.removeAllViews(); results.clear();
            summary.setVisibility(View.GONE); reportRow.setVisibility(View.GONE);
            progress.setMax(all.size()); progress.setProgress(0); progress.setVisibility(View.VISIBLE);
            runBtn.setEnabled(false); runBtn.setAlpha(0.6f);
        });
        int i = 0;
        for (Checks.Check c : all) {
            final String name = Checks.NAMES[i++];
            final int done = i;
            setStatus("Kontrol ediliyor " + i + "/" + all.size() + ": " + name);
            Checks.Result r;
            try { r = c.run(this::sh); }
            catch (Throwable t) { r = new Checks.Result(name, Checks.St.NODATA, "Hata: " + t.getMessage(), String.valueOf(t)); }
            if (r.st != Checks.St.NODATA || i - 1 == 3 || i - 1 == 5) {
                setStatus("Analiz ediliyor " + i + "/" + all.size() + ": " + name);
                Analyze.apply(i - 1, r, this::sh);
            }
            final Checks.Result fr = r;
            ui.post(() -> { results.add(fr); progress.setProgress(done); });
        }
        // brand / model specific checks from the device catalog
        try {
            setStatus("Cihaz kataloğu taranıyor…");
            Map<String, String> props = matchProfiles();
            Catalog c = catalog;
            if (c != null) {
                List<Checks.Result> extra = c.run(matched, props, this::sh);
                StringBuilder names = new StringBuilder();
                int n = 0;
                for (Catalog.Profile p : matched) { names.append(names.length() == 0 ? "" : ", ").append(p.title); n += p.checkCount(); }
                final String line = "Tanınan profiller: " + names + " · " + n + " ek kontrol, " + c.profiles.size() + " profillik katalog.";
                catalogLine = line;
                ui.post(() -> results.addAll(extra));
                setStatus(line);
            }
        } catch (Throwable t) {
            ui.post(() -> results.add(new Checks.Result("Cihaz kataloğu", Checks.St.NODATA, "Hata: " + t.getMessage(), String.valueOf(t))));
        }
        ui.post(() -> {
            // problems first
            List<Checks.Result> sorted = new ArrayList<>(results);
            sorted.sort(Comparator.comparingInt(x -> rank(x.st)));
            for (Checks.Result x : sorted) list.addView(card(x));
            int ok = 0, warn = 0, fail = 0;
            for (Checks.Result x : results) { if (x.st == Checks.St.OK) ok++; if (x.st == Checks.St.WARN) warn++; if (x.st == Checks.St.FAIL) fail++; }
            summary.removeAllViews();
            summary.addView(stat(String.valueOf(fail), "Sorun", RED), new LinearLayout.LayoutParams(0, -2, 1));
            space(summary, 8);
            summary.addView(stat(String.valueOf(warn), "Dikkat", YELLOW), new LinearLayout.LayoutParams(0, -2, 1));
            space(summary, 8);
            summary.addView(stat(String.valueOf(ok), "Tamam", GREEN), new LinearLayout.LayoutParams(0, -2, 1));
            summary.setVisibility(View.VISIBLE); reportRow.setVisibility(View.VISIBLE);
            progress.setVisibility(View.GONE);
            runBtn.setEnabled(true); runBtn.setAlpha(1f); runBtn.setText("↻  Tekrar test et");
            status.setText(fail > 0 ? "Bitti — kırmızı kartlara dikkat! Ayrıntı için karta dokun."
                    : warn > 0 ? "Bitti — sarı kartları oku. Ayrıntı için karta dokun." : "Bitti — otomatik kontrollerde sorun yok. Şimdi 3. adım.");
            if (!catalogLine.isEmpty()) status.append("\n" + catalogLine);
        });
    }

    static int rank(Checks.St s) {
        switch (s) { case FAIL: return 0; case WARN: return 1; case OK: return 2; case INFO: return 3; default: return 4; }
    }

    // ------------------------------------------------------------------ result views
    private View card(Checks.Result r) {
        LinearLayout outer = hbox();
        outer.setBackground(round(SURF, 14));
        outer.setClipToOutline(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        outer.setLayoutParams(lp);
        View stripe = new View(this);
        stripe.setBackgroundColor(color(r.st));
        outer.addView(stripe, new LinearLayout.LayoutParams(dp(5), -1));
        LinearLayout c = vbox();
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        outer.addView(c, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout top = hbox();
        TextView t = text(r.title, 15, TXT, true);
        top.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        TextView badge = text(label(r.st), 11, Color.WHITE, true);
        badge.setPadding(dp(8), dp(3), dp(8), dp(3));
        badge.setBackground(round(color(r.st), 99));
        top.addView(badge);
        c.addView(top);
        TextView s = text(r.summary, 13, 0xFFC9D1DC, false);
        s.setPadding(0, dp(6), 0, 0);
        s.setLineSpacing(dp(2), 1f);
        s.setTextIsSelectable(true);
        c.addView(s);
        if (r.note != null && !r.note.trim().isEmpty()) {
            LinearLayout nb = vbox();
            nb.setPadding(dp(12), dp(10), dp(12), dp(10));
            nb.setBackground(round(0xFF22262E, 10));
            TextView nh = text("💡 Yorum", 12, color(r.st) == GREY ? BLUE : color(r.st), true);
            nb.addView(nh);
            TextView nt = text(r.note, 13, TXT, false);
            nt.setLineSpacing(dp(2), 1f);
            nt.setPadding(0, dp(4), 0, 0);
            nt.setTextIsSelectable(true);
            nb.addView(nt);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
            nlp.topMargin = dp(10);
            c.addView(nb, nlp);
        }
        TextView more = text("Ham çıktıyı göster ▾", 12, BLUE, false);
        more.setPadding(0, dp(8), 0, 0);
        c.addView(more);
        TextView raw = text(r.raw.length() > 20000 ? r.raw.substring(0, 20000) + "\n…" : r.raw, 10, 0xFFB8C0CC, false);
        raw.setTypeface(Typeface.MONOSPACE);
        raw.setTextIsSelectable(true);
        raw.setPadding(dp(10), dp(8), dp(10), dp(8));
        raw.setBackground(round(BG, 8));
        raw.setVisibility(View.GONE);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(8);
        c.addView(raw, rp);
        View.OnClickListener tg = v -> {
            boolean show = raw.getVisibility() == View.GONE;
            raw.setVisibility(show ? View.VISIBLE : View.GONE);
            more.setText(show ? "Ham çıktıyı gizle ▴" : "Ham çıktıyı göster ▾");
        };
        outer.setOnClickListener(tg);
        more.setOnClickListener(tg);
        return outer;
    }

    private View stat(String n, String l, int col) {
        LinearLayout b = vbox();
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, dp(12), 0, dp(12));
        b.setBackground(round(SURF, 14));
        TextView nt = text(n, 26, col, true);
        nt.setGravity(Gravity.CENTER);
        b.addView(nt);
        TextView lt = text(l, 12, MUTED, false);
        lt.setGravity(Gravity.CENTER);
        b.addView(lt);
        return b;
    }

    static int color(Checks.St s) {
        switch (s) { case OK: return GREEN; case WARN: return YELLOW; case FAIL: return RED; case NODATA: return GREY; default: return BLUE; }
    }

    static String label(Checks.St s) {
        switch (s) { case OK: return "TAMAM"; case WARN: return "DİKKAT"; case FAIL: return "SORUN"; case NODATA: return "VERİ YOK"; default: return "BİLGİ"; }
    }

    private String report() {
        StringBuilder sb = new StringBuilder("Sonda raporu — " + deviceName + " — "
                + new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT).format(new Date()) + "\n\n");
        List<Checks.Result> sorted = new ArrayList<>(results);
        sorted.sort(Comparator.comparingInt(x -> rank(x.st)));
        for (Checks.Result r : sorted) sb.append("[").append(label(r.st)).append("] ").append(r.title).append("\n").append(r.summary)
                .append(r.note == null || r.note.isEmpty() ? "" : "\nYorum: " + r.note).append("\n\n");
        return sb.toString();
    }

    private void share() {
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report());
        startActivity(Intent.createChooser(i, "Rapor"));
    }

    private void copy() {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("rapor", report()));
        toast("Rapor kopyalandı");
    }

    // ------------------------------------------------------------------ UI helpers
    private LinearLayout vbox() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }

    private LinearLayout hbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout card(ViewGroup parent) {
        LinearLayout c = vbox();
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        c.setBackground(round(SURF, 18));
        parent.addView(c, new LinearLayout.LayoutParams(-1, -2));
        return c;
    }

    private View stepTitle(String n, String t) {
        LinearLayout r = hbox();
        TextView num = text(n, 13, Color.WHITE, true);
        num.setGravity(Gravity.CENTER);
        num.setBackground(round(ACCENT, 99));
        r.addView(num, new LinearLayout.LayoutParams(dp(26), dp(26)));
        TextView tt = text(t, 18, TXT, true);
        tt.setPadding(dp(10), 0, 0, 0);
        r.addView(tt);
        r.setPadding(0, 0, 0, dp(10));
        return r;
    }

    private TextView text(String s, int sp, int col, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(col);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return t;
    }

    private EditText field(ViewGroup parent, String label, String hint, int type, String val, LinearLayout.LayoutParams lp) {
        LinearLayout box = vbox();
        TextView l = text(label, 12, MUTED, false);
        l.setPadding(dp(2), dp(8), 0, dp(4));
        box.addView(l);
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(0xFF5C6370);
        e.setTextColor(TXT);
        e.setTextSize(16);
        e.setInputType(type);
        e.setText(val);
        e.setSingleLine(true);
        e.setBackground(round(SURF2, 12));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        box.addView(e, new LinearLayout.LayoutParams(-1, -2));
        parent.addView(box, lp != null ? lp : new LinearLayout.LayoutParams(-1, -2));
        return e;
    }

    private Button button(String s, int bgc, int fg) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setTextSize(15);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setStateListAnimator(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(bgc, 14), null));
        b.setPadding(dp(8), 0, dp(8), 0);
        return b;
    }

    private void tool(LinearLayout row, String label, String cmd) {
        Button b = button(label, SURF2, TXT);
        b.setTextSize(13);
        b.setOnClickListener(v -> action(cmd));
        row.addView(b, new LinearLayout.LayoutParams(0, dp(44), 1));
    }

    private void space(ViewGroup p, int d) {
        View v = new View(this);
        p.addView(v, p instanceof LinearLayout && ((LinearLayout) p).getOrientation() == LinearLayout.HORIZONTAL
                ? new LinearLayout.LayoutParams(dp(d), 1) : new LinearLayout.LayoutParams(1, dp(d)));
    }

    /** One numbered line of the pairing guide. */
    private void guideRow(ViewGroup parent, String n, String s) {
        LinearLayout r = hbox();
        r.setGravity(Gravity.TOP);
        TextView num = text(n, 11, ACCENT, true);
        num.setGravity(Gravity.CENTER);
        num.setBackground(outlined(0x00000000, ACCENT, 99));
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(dp(20), dp(20));
        nl.topMargin = dp(1);
        r.addView(num, nl);
        TextView t = text(s, 13, MUTED, false);
        t.setPadding(dp(10), 0, 0, 0);
        t.setLineSpacing(dp(2), 1f);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        r.setPadding(0, dp(3), 0, dp(3));
        parent.addView(r);
    }

    private GradientDrawable outlined(int fill, int stroke, int r) {
        GradientDrawable g = round(fill, r);
        g.setStroke(dp(1), (stroke & 0x00FFFFFF) | 0x88000000);
        return g;
    }

    private GradientDrawable round(int c, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(c);
        g.setCornerRadius(dp(r));
        return g;
    }

    private void hideKeyboard() {
        View f = getCurrentFocus();
        if (f != null) ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(f.getWindowToken(), 0);
    }

    private int num(EditText e) { try { return Integer.parseInt(e.getText().toString().trim()); } catch (Exception x) { return -1; } }
    private void setStatus(String s) { ui.post(() -> status.setText(s)); }
    private void toast(String s) { ui.post(() -> Toast.makeText(this, s, Toast.LENGTH_SHORT).show()); }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
