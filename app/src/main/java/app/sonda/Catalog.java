package app.sonda;

import java.util.*;
import java.util.regex.*;

/**
 * Device capability catalog: brand / model specific checks and test-menu shortcuts described as data
 * (assets/catalog/*.json) instead of code. See docs/catalog.md for the format.
 *
 * Flow: getprop fingerprint → matching profiles → every matched check runs (all shell checks in one batch)
 * → one result card per profile. A check whose data the phone does not expose is listed as "no data",
 * never as passed.
 */
public final class Catalog {

    public static final class Profile {
        public final String id, title;
        final Map<String, Object> match;
        final List<Map<String, Object>> checks = new ArrayList<>();
        public final List<Tool> tools = new ArrayList<>();
        Profile(String id, String title, Map<String, Object> match) { this.id = id; this.title = title; this.match = match; }
        public int checkCount() { return checks.size(); }
    }

    /** A shortcut that opens a hidden test / diagnostic screen on the target. */
    public static final class Tool {
        public final String label, hint, dial;
        public final List<String> activities;
        Tool(String label, String hint, List<String> activities, String dial) {
            this.label = label; this.hint = hint; this.activities = activities; this.dial = dial;
        }
    }

    public final List<Profile> profiles = new ArrayList<>();

    // ------------------------------------------------------------------ loading + validation

    /** Parses and validates catalog files. Throws IllegalArgumentException naming the file and the problem. */
    public static Catalog load(Map<String, String> files) {
        Catalog c = new Catalog();
        for (Map.Entry<String, String> f : files.entrySet()) {
            try { c.add(f.getValue()); }
            catch (RuntimeException e) { throw new IllegalArgumentException(f.getKey() + ": " + e.getMessage(), e); }
        }
        // generic profiles (empty match) go last so brand-specific cards and tools come first
        c.profiles.sort(Comparator.comparingInt(p -> p.match.isEmpty() ? 1 : 0));
        return c;
    }

    @SuppressWarnings("unchecked")
    private void add(String json) {
        Map<String, Object> root = (Map<String, Object>) MiniJson.parse(json);
        String id = str(root, "id"), title = str(root, "title");
        if (id.isEmpty() || title.isEmpty()) throw new IllegalArgumentException("profile needs id and title");
        Map<String, Object> match = root.get("match") instanceof Map ? (Map<String, Object>) root.get("match") : new HashMap<>();
        Profile p = new Profile(id, title, match);
        for (Object o : list(root, "checks")) {
            Map<String, Object> ch = (Map<String, Object>) o;
            validateCheck(id, ch);
            p.checks.add(ch);
        }
        for (Object o : list(root, "tools")) {
            Map<String, Object> t = (Map<String, Object>) o;
            List<String> acts = new ArrayList<>();
            for (Object a : list(t, "activities")) {
                String s = String.valueOf(a);
                if (!s.matches("[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+")) throw new IllegalArgumentException("bad activity: " + s);
                acts.add(s);
            }
            String dial = str(t, "dial");
            if (!dial.isEmpty() && !dial.matches("[*#0-9]+")) throw new IllegalArgumentException("bad dial code: " + dial);
            p.tools.add(new Tool(str(t, "label"), str(t, "hint"), acts, dial));
        }
        profiles.add(p);
    }

    private static void validateCheck(String pid, Map<String, Object> ch) {
        String id = str(ch, "id"), type = str(ch, "type");
        if (id.isEmpty() || str(ch, "title").isEmpty()) throw new IllegalArgumentException(pid + ": check needs id and title");
        switch (type) {
            case "prop":
                if (!str(ch, "prop").matches("[A-Za-z0-9_.\\-]+")) throw new IllegalArgumentException(id + ": bad prop name");
                break;
            case "file":
                if (!str(ch, "path").matches("/[A-Za-z0-9_./\\-*:@]+")) throw new IllegalArgumentException(id + ": bad path");
                break;
            case "shell":
                String why = unsafe(str(ch, "cmd"));
                if (why != null) throw new IllegalArgumentException(id + ": command is not read-only (" + why + ")");
                break;
            default: throw new IllegalArgumentException(id + ": unknown type '" + type + "'");
        }
        if (!str(ch, "extract").isEmpty()) Pattern.compile(str(ch, "extract"));
        for (Object r : list(ch, "rules")) {
            @SuppressWarnings("unchecked") Map<String, Object> rule = (Map<String, Object>) r;
            String when = str(rule, "when");
            if (!when.matches("(eq|ne|in|re|lt|le|gt|ge|od):.*|any|empty")) throw new IllegalArgumentException(id + ": bad rule '" + when + "'");
            if (when.startsWith("re:")) Pattern.compile(when.substring(3));
            if (!str(rule, "status").matches("OK|WARN|FAIL|INFO")) throw new IllegalArgumentException(id + ": bad status");
        }
    }

    private static final Pattern WRITE_CMD = Pattern.compile(
            "(^|[;&|(\\s])(rm|rmdir|mv|cp|dd|tee|touch|mkdir|chmod|chown|chcon|setprop|reboot|svc|kill|killall|pkill|wipe|"
            + "format|mkfs|mount|umount|input|monkey|sendevent|resetprop|su)(\\s|$|;)"
            + "|settings\\s+(put|delete|reset)|content\\s+(insert|update|delete|call)"
            + "|\\bpm\\s+(clear|uninstall|disable\\S*|enable|hide|unhide|suspend|grant|revoke|install\\S*|set-\\S+|reset-\\S+|trim-caches)"
            + "|\\bam\\s+(force-stop|kill\\S*|broadcast|start\\S*|stop\\S*|crash|instrument|clear-\\S+)"
            + "|\\bcmd\\s+\\S+\\s+(set\\S*|put|reset|enable|disable|clear)\\b");

    /** Returns why a catalog command could change the target phone, or null when it only reads. */
    static String unsafe(String cmd) {
        if (cmd == null || cmd.trim().isEmpty()) return "empty";
        String c = cmd.replace("2>/dev/null", "").replace(">/dev/null", "").replace("2>&1", "");
        if (c.contains(">")) return "output redirection";
        if (c.contains("`")) return "backticks";
        Matcher m = WRITE_CMD.matcher(c);
        return m.find() ? m.group().trim() : null;
    }

    // ------------------------------------------------------------------ matching

    /** Parses `getprop` output into a map. */
    public static Map<String, String> props(String getprop) {
        Map<String, String> m = new HashMap<>();
        Matcher x = Pattern.compile("^\\[([^\\]]+)\\]: \\[(.*)\\]\\s*$", Pattern.MULTILINE).matcher(getprop == null ? "" : getprop);
        while (x.find()) m.put(x.group(1), x.group(2));
        return m;
    }

    public List<Profile> match(Map<String, String> p) {
        List<Profile> out = new ArrayList<>();
        for (Profile pr : profiles) if (matches(pr.match, p)) out.add(pr);
        return out;
    }

    static boolean matches(Map<String, Object> m, Map<String, String> p) {
        String man = lc(p.get("ro.product.manufacturer")), brand = lc(p.get("ro.product.brand"));
        int sdk = parseInt(p.get("ro.build.version.sdk"), 0);
        if (m.containsKey("manufacturer") && !anyEq(m.get("manufacturer"), man, brand)) return false;
        if (m.containsKey("brand") && !anyEq(m.get("brand"), brand, lc(p.get("ro.product.system.brand")))) return false;
        if (m.containsKey("model_re") && !Pattern.compile(String.valueOf(m.get("model_re")), Pattern.CASE_INSENSITIVE)
                .matcher(nz(p.get("ro.product.model"))).find()) return false;
        if (m.containsKey("sdk_min") && sdk < ((Number) m.get("sdk_min")).intValue()) return false;
        if (m.containsKey("prop_present")) {
            boolean any = false;
            for (Object k : (List<?>) m.get("prop_present")) if (!nz(p.get(String.valueOf(k))).isEmpty()) any = true;
            if (!any) return false;
        }
        return true;
    }

    private static boolean anyEq(Object list, String... vals) {
        for (Object o : (List<?>) list) for (String v : vals) if (lc(String.valueOf(o)).equals(v)) return true;
        return false;
    }

    // ------------------------------------------------------------------ running

    /** Runs every check of the matched profiles. One result card per profile with at least one answer. */
    public List<Checks.Result> run(List<Profile> matched, Map<String, String> props, Checks.Shell sh) {
        // one shell round trip for all shell/file checks
        StringBuilder batch = new StringBuilder();
        Map<String, String> outs = new HashMap<>();
        int n = 0;
        for (Profile pr : matched) for (Map<String, Object> ch : pr.checks) {
            String type = str(ch, "type"), key = pr.id + "." + str(ch, "id");
            String cmd = type.equals("shell") ? str(ch, "cmd") : type.equals("file") ? "cat " + str(ch, "path") + " 2>/dev/null" : null;
            if (cmd == null) continue;
            batch.append("echo '@@SONDA@@").append(key).append("'; ( ").append(cmd).append(" ) 2>/dev/null; ");
            n++;
        }
        if (n > 0) {
            String all;
            try { all = sh.run(batch.toString(), Math.min(90, 15 + 3 * n)); } catch (Exception e) { all = ""; }
            String[] parts = all.split("@@SONDA@@");
            for (int i = 1; i < parts.length; i++) {
                int nl = parts[i].indexOf('\n');
                if (nl < 0) { outs.put(parts[i].trim(), ""); continue; }
                outs.put(parts[i].substring(0, nl).trim(), parts[i].substring(nl + 1));
            }
        }

        List<Checks.Result> results = new ArrayList<>();
        for (Profile pr : matched) {
            if (pr.checks.isEmpty()) continue;
            Checks.St worst = null;
            StringBuilder sum = new StringBuilder(), raw = new StringBuilder(), none = new StringBuilder();
            for (Map<String, Object> ch : pr.checks) {
                String type = str(ch, "type"), key = pr.id + "." + str(ch, "id"), title = str(ch, "title");
                String out = type.equals("prop") ? nz(props.get(str(ch, "prop"))) : nz(outs.get(key));
                String v = extract(ch, out);
                raw.append("== ").append(title).append(" ==\n").append(out.trim()).append("\n");
                String[] verdict = judge(ch, v);
                if (verdict == null) { none.append(none.length() == 0 ? "" : ", ").append(title); continue; }
                Checks.St st = Checks.St.valueOf(verdict[0]);
                if (st == Checks.St.FAIL && Boolean.FALSE.equals(ch.get("verified"))) st = Checks.St.WARN;   // unverified rule never fails a phone
                String icon = st == Checks.St.OK ? "✔ " : st == Checks.St.WARN ? "⚠ " : st == Checks.St.FAIL ? "✖ " : "• ";
                sum.append(icon).append(title).append(": ").append(verdict[1]).append('\n');
                if (st != Checks.St.INFO && (worst == null || worse(st, worst))) worst = st;
            }
            if (sum.length() == 0 && none.length() == 0) continue;
            if (none.length() > 0) {
                int k = none.toString().split(", ").length;
                sum.append("○ ").append(k).append(" kontrol bu telefonda okunamadı (izin yok ya da desteklenmiyor) — ayrıntıda.\n");
                raw.insert(0, "Okunamayanlar: " + none + "\n\n");
            }
            Checks.Result r = new Checks.Result(pr.title, worst == null ? (sum.indexOf("• ") >= 0 ? Checks.St.INFO : Checks.St.NODATA) : worst,
                    sum.toString().trim(), raw.toString());
            results.add(r);
        }
        return results;
    }

    private static boolean worse(Checks.St a, Checks.St b) { return sev(a) > sev(b); }

    private static int sev(Checks.St s) { return s == Checks.St.FAIL ? 3 : s == Checks.St.WARN ? 2 : s == Checks.St.OK ? 1 : 0; }

    static String extract(Map<String, Object> ch, String out) {
        String ex = str(ch, "extract");
        if (ex.isEmpty()) return out.trim();
        Matcher m = Pattern.compile(ex, Pattern.MULTILINE).matcher(out);
        return m.find() ? (m.groupCount() >= 1 && m.group(1) != null ? m.group(1) : m.group()).trim() : "";
    }

    /** First matching rule → {status, note}. null when the phone gave no data and no rule covers that. */
    @SuppressWarnings("unchecked")
    static String[] judge(Map<String, Object> ch, String v) {
        String shown = v.length() > 80 ? v.substring(0, 80) + "…" : v;
        for (Object o : list(ch, "rules")) {
            Map<String, Object> r = (Map<String, Object>) o;
            String when = str(r, "when");
            if (ruleHits(when, v)) return new String[]{str(r, "status"), str(r, "note").replace("{v}", shown)};
        }
        if (v.isEmpty()) return null;
        return new String[]{"INFO", shown};
    }

    static boolean ruleHits(String when, String v) {
        if (when.equals("empty")) return v.isEmpty();
        if (v.isEmpty()) return false;
        if (when.equals("any")) return true;
        String arg = when.substring(3);
        switch (when.substring(0, 2)) {
            case "eq": return v.equalsIgnoreCase(arg);
            case "ne": return !v.equalsIgnoreCase(arg);
            case "in": for (String a : arg.split("\\|")) if (v.equalsIgnoreCase(a)) return true; return false;
            case "re": return Pattern.compile(arg, Pattern.CASE_INSENSITIVE | Pattern.MULTILINE).matcher(v).find();
            case "od": {   // date (YYYY-MM-DD) older than N days
                Matcher d = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})").matcher(v);
                if (!d.find()) return false;
                java.time.LocalDate when2 = java.time.LocalDate.of(Integer.parseInt(d.group(1)), Integer.parseInt(d.group(2)), Integer.parseInt(d.group(3)));
                return java.time.temporal.ChronoUnit.DAYS.between(when2, java.time.LocalDate.now()) > Long.parseLong(arg.trim());
            }
            default:
                Double x = number(v);
                if (x == null) return false;
                double a = Double.parseDouble(arg);
                switch (when.substring(0, 2)) {
                    case "lt": return x < a;
                    case "le": return x <= a;
                    case "gt": return x > a;
                    case "ge": return x >= a;
                }
                return false;
        }
    }

    static Double number(String v) {
        Matcher m = Pattern.compile("-?\\d+(?:\\.\\d+)?").matcher(v);
        return m.find() ? Double.valueOf(m.group()) : null;
    }

    // ------------------------------------------------------------------ helpers

    static String str(Map<String, Object> m, String k) { Object o = m.get(k); return o == null ? "" : String.valueOf(o); }

    static List<?> list(Map<String, Object> m, String k) { Object o = m.get(k); return o instanceof List ? (List<?>) o : Collections.emptyList(); }

    static String nz(String s) { return s == null ? "" : s; }

    static String lc(String s) { return nz(s).trim().toLowerCase(Locale.ROOT); }

    static int parseInt(String s, int d) { try { return Integer.parseInt(nz(s).trim()); } catch (Exception e) { return d; } }
}
