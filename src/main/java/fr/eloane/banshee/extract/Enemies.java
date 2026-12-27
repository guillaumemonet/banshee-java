package fr.eloane.banshee.extract;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Banshee (AGA) enemy waves / attack scripts decoder.
 *
 * <p>Level file layout:
 * <ul>
 *   <li>spawn list (header +0x1c), walked against the scroll position</li>
 *   <li>enemy type definitions (table at header +0x0e): movement, animation and death scripts</li>
 *   <li>scripts: 45 opcodes (opcode word = index*4); opcode 8 calls a special routine (sub-op)</li>
 * </ul>
 * All script offsets (jumps, type scripts) are relative to header +0x12 ("script base").
 *
 * <p>Decoded values can be dumped as JSON / text:
 * instructions are ordered maps {@code op, args[, yields][, forever]}; an argument is an
 * {@link Integer}, a {@link String} ({@code "0x.."}, {@code "@NNNN"}, {@code "self[0x..]"}, {@code "typeN"}),
 * a {@code List<Integer>} (frame block) or an ordered map (aim block). The special routine names
 * come from the classpath resource {@code natives.json}.
 */
public final class Enemies {

    private Enemies() {
    }

    // ---------------------------------------------------------------- file layout

    static int u16(byte[] d, int p) {
        return Bytes.u16(d, p);
    }

    static int s16(byte[] d, int p) {
        return (short) Bytes.u16(d, p);
    }

    static long u32(byte[] d, int p) {
        return Bytes.u32(d, p) & 0xffffffffL;
    }

    public record Header(int typeTable, int scriptBase, int spawnList) {
    }

    public static Header header(byte[] d) {
        return new Header((int) u32(d, 0x0e), (int) u32(d, 0x12), (int) u32(d, 0x1c));
    }

    /** One 12-byte spawn record. */
    public record Spawn(int index, int trigger, int x, int y, int type, int typeOffset, int flags, int energy,
                        boolean clipRelative, boolean frontList, int bonus, int fileOffset) {
    }

    /** 12-byte records, sorted by trigger, terminated by a negative trigger (0x105b2). */
    public static List<Spawn> spawnList(byte[] d) {
        int p = header(d).spawnList();
        List<Spawn> out = new ArrayList<>();
        while (s16(d, p) >= 0) {
            int trig = s16(d, p), x = s16(d, p + 2), y = s16(d, p + 4);
            int toff = u16(d, p + 6), flags = u16(d, p + 8), param = u16(d, p + 10);
            out.add(new Spawn(out.size(), trig, x, y - 2, toff / 4, toff, flags, flags & 0x3fff,
                    (flags & 0x8000) != 0, (flags & 0x4000) != 0, param, p));
            p += 12;
        }
        return out;
    }

    public static int typeCount(byte[] d) {
        Header h = header(d);
        return Math.floorDiv(h.scriptBase() - h.typeTable(), 4);
    }

    /** Enemy type definition (0x10640..0x10778) plus its decoded scripts. */
    public static final class TypeDef {
        public int type, fileOffset, animScript, flags, clipX, clipY, targetPriority, moveScript;
        /** null = none (offset 0). */
        public Integer deathScript;
        public int deathFlags;
        /** move_script, anim_script[, death_script] (offset -> instruction). */
        public final Map<String, Map<Integer, Map<String, Object>>> scripts = new LinkedHashMap<>();
        public List<Integer> children;

        /** Entry offset of a script slot. */
        public int entry(String key) {
            return switch (key) {
                case "move_script" -> moveScript;
                case "anim_script" -> animScript;
                default -> deathScript;
            };
        }
    }

    public static TypeDef typeDef(byte[] d, int t) {
        Header h = header(d);
        int p = (int) u32(d, h.typeTable() + 4 * t);
        TypeDef td = new TypeDef();
        td.type = t;
        td.fileOffset = p;
        td.animScript = s16(d, p);
        td.flags = u16(d, p + 2);
        td.clipY = s16(d, p + 4);
        td.clipX = s16(d, p + 6);
        td.targetPriority = u16(d, p + 8);
        td.deathScript = s16(d, p + 10);
        td.moveScript = p + 12 - h.scriptBase();
        return td;
    }

    // ---------------------------------------------------------------- script decoding

    /** Result of an operand read: value (Integer or String ref) and next position. */
    private record Val(Object v, int q) {
    }

    /** Operand reader (idiom at 0x112a6): 0 -> immediate, 0x4000+k -> player.k, 0x8000+k -> global.k, 0xC000+k -> self.k. */
    private static Val val(byte[] d, int p) {
        int w = u16(d, p);
        if (w == 0) {
            return new Val(s16(d, p + 2), p + 4);
        }
        if (w < 0x4000) {       // not a valid reference: the data simply holds the value (e.g. 9999 = forever)
            return new Val(w, p + 2);
        }
        return new Val(refName(w), p + 2);
    }

    static String refName(int w) {
        if (w >= 0xC000) {
            return "self[0x" + Integer.toHexString(w - 0xC000) + "]";
        }
        if (w >= 0x8000) {
            return "glob[0x" + Integer.toHexString(w - 0x8000) + "]";
        }
        if (w >= 0x4000) {
            return "player[0x" + Integer.toHexString(w - 0x4000) + "]";
        }
        return "raw[0x" + Integer.toHexString(w) + "]";
    }

    /** Hex with zero padding (negative values: '-' then zero padding to the total width). */
    static String pyHex(long v, int width) {
        String s = Long.toHexString(Math.abs(v));
        String sign = v < 0 ? "-" : "";
        int pad = width - sign.length() - s.length();
        return sign + (pad > 0 ? "0".repeat(pad) : "") + s;
    }

    /**
     * Operand kinds: V = VAL (1-2 words), R = ref, T = jump target, w = signed word, u = unsigned word,
     * F = frame block, A = aim block, S = shot, N = native sub-op, Y = type, L = long.
     */
    static final String[][] OPS = {
        {"frame", "V F"}, {"move", "w w V"}, {"accel_from", "w w w w V"}, {"accel", "w w V"},
        {"sound_rnd", "u u u"}, {"set", "V R"}, {"add", "V R"}, {"sub", "V R"}, {"native", "N"},
        {"sound", "u u u"}, {"jeq", "V R T"}, {"jne", "V R T"}, {"jlt", "V R T"}, {"jgt", "V R T"},
        {"spawn", "Y u"}, {"spawn_at", "V V w w Y u"}, {"jmp", "T"}, {"sound_mod", "w w w w"},
        {"shot", "S"}, {"loop", "R T V"}, {"kill", ""}, {"wait", "u"}, {"mul8", "V R"}, {"div8", "V R"},
        {"anim_wait", "u"}, {"inc_wrap", "w w R u"}, {"dec_wrap", "w w R u"}, {"pingpong", "w w R u"},
        {"damp", "w w V"}, {"bonus", "w w w w w"}, {"score", "u L"}, {"wobble8", "w w w w w w w w"},
        {"wobble4", "w w w w"}, {"face_player", "A V"}, {"face_velocity", "A V"}, {"shot_v", "u w w V V"},
        {"set_script", "u T"}, {"home", "w w u"}, {"rnd_jmp", "T u u"}, {"score_sub", "L u"},
        {"event", "u"}, {"effect", "V w w"}, {"mega_flash", ""}, {"target_nearest_player", ""}, {"keep", "V"},
    };

    /** Operands of the native sub-ops ('I' = VAL holding a type index, 'X' = 3-way jump table). */
    static final Map<Integer, String> NATIVE = Map.ofEntries(
            Map.entry(0, "V"), Map.entry(2, "V V"), Map.entry(5, "T"), Map.entry(14, "V V"), Map.entry(16, "V I"),
            Map.entry(20, "T"), Map.entry(24, "T"), Map.entry(26, "V V V"), Map.entry(58, "T"), Map.entry(59, "V"),
            Map.entry(68, "u"), Map.entry(75, "w w"), Map.entry(87, "V"), Map.entry(88, "V"), Map.entry(102, "T"),
            Map.entry(104, "T"), Map.entry(107, "T"), Map.entry(109, "X"), Map.entry(110, "X"), Map.entry(120, "V"),
            Map.entry(125, "V V"));
    /** Sub-ops that never fall through to the next instruction. */
    static final Set<Integer> NATIVE_ENDS = Set.of(20, 30, 31, 37, 47, 48, 51, 56, 57, 60, 65, 76, 77, 79, 80, 82,
            84, 94, 100, 101, 109, 110, 121, 123, 124, 53, 89);
    static final Set<Integer> YIELDS = Set.of(0, 1, 2, 3, 21, 24, 25, 26, 27, 28, 33, 34, 37, 44);
    static final Set<Integer> ENDS = Set.of(16, 20, 38);
    /** A duration of 9999 ticks = wait forever (data of the next type follows). */
    static final int FOREVER = 9999;
    static final Set<Integer> DURATION_OPS = Set.of(0, 1, 2, 3, 21, 24, 28, 33, 34, 44);

    /** natives.json: sub-op -> {name}, sorted by sub-op. */
    public static final Map<Integer, Map<String, Object>> NATIVE_INFO = loadNatives();

    private static Map<Integer, Map<String, Object>> loadNatives() {
        try (InputStream in = Enemies.class.getResourceAsStream("natives.json")) {
            Map<Integer, Map<String, Object>> out = new TreeMap<>();
            if (in == null) {
                return out;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) new Json(new String(in.readAllBytes(), StandardCharsets.UTF_8)).value();
            for (Map.Entry<String, Object> e : m.entrySet()) {
                @SuppressWarnings("unchecked")
                Map<String, Object> v = (Map<String, Object>) e.getValue();
                out.put(Integer.parseInt(e.getKey()), v);
            }
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String nativeName(int sub) {
        Map<String, Object> v = NATIVE_INFO.get(sub);
        return v == null ? "unknown" : (String) v.get("name");
    }

    private static int argAsInt(Object last) {
        if (last instanceof String s && s.startsWith("0x")) {
            return Integer.parseInt(s.substring(2), 16);
        }
        return last instanceof Integer i ? i : Integer.MIN_VALUE;
    }

    /** Follows control flow from {@code start} (offset from script base). Returns {offset: instr}. */
    public static Map<Integer, Map<String, Object>> decodeScript(byte[] d, int base, int start, Set<Integer> typesSeen) {
        Map<Integer, Map<String, Object>> instrs = new HashMap<>();
        Deque<Integer> todo = new ArrayDeque<>();
        todo.push(start);
        while (!todo.isEmpty()) {
            int off = todo.pop();
            while (!instrs.containsKey(off)) {
                int p = base + off;
                if (p < 0 || p + 2 > d.length) {
                    break;
                }
                int w = u16(d, p);
                if ((w & 3) != 0 || w / 4 >= OPS.length) {
                    // not an opcode: raw data read by native code, or the next type definition
                    List<Object> raw = new ArrayList<>();
                    for (int i = 0; i < 8; i++) {
                        if (p + 2 * i + 2 <= d.length) {
                            raw.add("0x" + pyHex(u16(d, p + 2 * i), 4));
                        }
                    }
                    instrs.put(off, PyJson.obj("op", "data", "args", raw));
                    break;
                }
                int op = w / 4;
                String name = OPS[op][0];
                String kinds = OPS[op][1];
                int q = p + 2;
                List<Object> args = new ArrayList<>();
                boolean ends = ENDS.contains(op);
                for (String k : kinds.isEmpty() ? new String[0] : kinds.split(" ")) {
                    switch (k) {
                        case "V" -> {
                            Val v = val(d, q);
                            q = v.q();
                            args.add(v.v());
                        }
                        case "R" -> {
                            args.add(refName(u16(d, q)));
                            q += 2;
                        }
                        case "T" -> {
                            int t = s16(d, q);
                            q += 2;
                            args.add("@" + pyHex(t, 4));
                            // set_script to the death slot (0x2c): target starts with a flags word
                            todo.push(op == 36 && "0x2c".equals(args.get(0)) ? t + 2 : t);
                        }
                        case "Y" -> {
                            int t = u16(d, q);
                            q += 2;
                            args.add("type" + t / 4);
                            typesSeen.add(t / 4);
                        }
                        case "w" -> {
                            args.add(s16(d, q));
                            q += 2;
                        }
                        case "u" -> {
                            args.add("0x" + Integer.toHexString(u16(d, q)));
                            q += 2;
                        }
                        case "L" -> {
                            args.add("0x" + pyHex(u32(d, q), 8));
                            q += 4;
                        }
                        case "F" -> {
                            int n = s16(d, q);  // signed: -1 = empty list
                            List<Integer> blk = new ArrayList<>();
                            for (int i = 0; i < n + 2; i++) {
                                blk.add(s16(d, q + 2 * i));
                            }
                            args.add(blk);
                            q += 4 + 2 * n;
                        }
                        case "A" -> {
                            int mode = s16(d, q);
                            args.add(PyJson.obj("dirs", mode < 0 ? 8 : 16, "mul", s16(d, q + 2), "add", s16(d, q + 4),
                                    "dest", refName(u16(d, q + 6))));
                            q += 8;
                        }
                        case "S" -> {
                            int spr = u16(d, q), a = u16(d, q + 2);
                            if (a == 0x8000) {
                                args.add("0x" + Integer.toHexString(spr));
                                args.add(refName(0xC000 + u16(d, q + 4)));
                                args.add(refName(0xC000 + u16(d, q + 6)));
                                q += 8;
                            } else {
                                args.add("0x" + Integer.toHexString(spr));
                                args.add(s16(d, q + 2));
                                args.add(s16(d, q + 4));
                                q += 6;
                            }
                        }
                        case "N" -> {
                            int sub = u16(d, q) / 4;
                            q += 2;
                            name = "native_" + sub + "_" + nativeName(sub);
                            ends = ends || NATIVE_ENDS.contains(sub);
                            String nk = NATIVE.getOrDefault(sub, "");
                            for (String k2 : nk.isEmpty() ? new String[0] : nk.split(" ")) {
                                switch (k2) {
                                    case "V", "I" -> {
                                        Val v = val(d, q);
                                        q = v.q();
                                        Object o = v.v();
                                        if (k2.equals("I") && o instanceof Integer iv) {
                                            typesSeen.add(iv);
                                            o = "type" + iv;
                                        }
                                        args.add(o);
                                    }
                                    case "u" -> {
                                        args.add("0x" + Integer.toHexString(u16(d, q)));
                                        q += 2;
                                    }
                                    case "w" -> {
                                        args.add(s16(d, q));
                                        q += 2;
                                    }
                                    case "X" -> {
                                        for (int j = 0; j < 3; j++) {
                                            int t = s16(d, q);
                                            q += 2;
                                            args.add("@" + pyHex(t, 4));
                                            todo.push(t);
                                        }
                                    }
                                    default -> {
                                        int t = s16(d, q);
                                        q += 2;
                                        args.add("@" + pyHex(t, 4));
                                        todo.push(t);
                                    }
                                }
                            }
                        }
                        default -> throw new IllegalStateException(k);
                    }
                }
                Map<String, Object> ins = PyJson.obj("op", name, "args", args);
                instrs.put(off, ins);
                if (op == 0 && args.get(0) instanceof Integer n0 && n0 >= 0 || YIELDS.contains(op) && op != 0) {
                    ins.put("yields", true);
                }
                if (DURATION_OPS.contains(op) && !args.isEmpty()) {
                    Object last = (op != 0 && op != 21 && op != 24) ? args.get(args.size() - 1) : args.get(0);
                    int lv = argAsInt(last);
                    if (lv != Integer.MIN_VALUE && lv >= FOREVER) {
                        ins.put("forever", true);
                        ends = true;
                    }
                }
                if (ends) {
                    break;
                }
                off = q - base;
            }
        }
        return instrs;
    }

    /** Text of a decoded argument. */
    static String pyStr(Object x) {
        if (x instanceof List<?> l) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < l.size(); i++) {
                sb.append(i > 0 ? ", " : "").append(pyRepr(l.get(i)));
            }
            return sb.append(']').toString();
        }
        if (x instanceof Map<?, ?> m) {
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                sb.append(first ? "" : ", ").append(pyRepr(e.getKey())).append(": ").append(pyRepr(e.getValue()));
                first = false;
            }
            return sb.append('}').toString();
        }
        if (x instanceof Boolean b) {
            return b ? "True" : "False";
        }
        return String.valueOf(x);
    }

    private static String pyRepr(Object x) {
        return x instanceof String s ? "'" + s + "'" : pyStr(x);
    }

    public static List<String> formatScript(Map<Integer, Map<String, Object>> instrs) {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<Integer, Map<String, Object>> e : new TreeMap<>(instrs).entrySet()) {
            Map<String, Object> i = e.getValue();
            StringBuilder a = new StringBuilder();
            List<?> args = (List<?>) i.get("args");
            for (int k = 0; k < args.size(); k++) {
                a.append(k > 0 ? ", " : "").append(pyStr(args.get(k)));
            }
            lines.add(String.format("  @%s  %-22s %s", pyHex(e.getKey(), 4), i.get("op"), a));
        }
        return lines;
    }

    /** Decoded level: header, spawns, types (sorted by type number). */
    public record Level(Header header, List<Spawn> spawns, TreeMap<Integer, TypeDef> types) {
    }

    public static Level decodeLevel(byte[] d) {
        Header h = header(d);
        int base = h.scriptBase();
        List<Spawn> spawns = spawnList(d);
        TreeSet<Integer> used = new TreeSet<>();
        for (Spawn s : spawns) {
            used.add(s.type());
        }
        TreeMap<Integer, TypeDef> done = new TreeMap<>();
        List<Integer> todo = new ArrayList<>(used);
        while (!todo.isEmpty()) {
            int t = todo.remove(todo.size() - 1);
            if (done.containsKey(t) || t >= typeCount(d)) {
                continue;
            }
            TypeDef td = typeDef(d, t);
            Set<Integer> seen = new TreeSet<>();
            td.scripts.put("move_script", decodeScript(d, base, td.moveScript, seen));
            td.scripts.put("anim_script", decodeScript(d, base, td.animScript, seen));
            // death script: first word = new flags, code follows; offset 0 = none
            if (td.deathScript != 0) {
                td.deathFlags = u16(d, base + td.deathScript);
                td.scripts.put("death_script", decodeScript(d, base, td.deathScript + 2, seen));
            } else {
                td.deathScript = null;
            }
            td.children = new ArrayList<>(seen);
            done.put(t, td);
            for (int c : seen) {
                if (!done.containsKey(c)) {
                    todo.add(c);
                }
            }
        }
        return new Level(h, spawns, done);
    }

    // ---------------------------------------------------------------- minimal JSON reader (order-preserving)

    /** Objects -> LinkedHashMap, arrays -> ArrayList, numbers -> Integer when integral else Double. */
    static final class Json {
        private final String s;
        private int p;

        Json(String s) {
            this.s = s;
        }

        private void ws() {
            while (p < s.length() && Character.isWhitespace(s.charAt(p))) {
                p++;
            }
        }

        Object value() {
            ws();
            char c = s.charAt(p);
            switch (c) {
                case '{' -> {
                    p++;
                    Map<String, Object> m = new LinkedHashMap<>();
                    ws();
                    if (s.charAt(p) == '}') {
                        p++;
                        return m;
                    }
                    while (true) {
                        ws();
                        String k = string();
                        ws();
                        expect(':');
                        m.put(k, value());
                        ws();
                        if (s.charAt(p) == ',') {
                            p++;
                            continue;
                        }
                        expect('}');
                        return m;
                    }
                }
                case '[' -> {
                    p++;
                    List<Object> l = new ArrayList<>();
                    ws();
                    if (s.charAt(p) == ']') {
                        p++;
                        return l;
                    }
                    while (true) {
                        l.add(value());
                        ws();
                        if (s.charAt(p) == ',') {
                            p++;
                            continue;
                        }
                        expect(']');
                        return l;
                    }
                }
                case '"' -> {
                    return string();
                }
                case 't' -> {
                    p += 4;
                    return Boolean.TRUE;
                }
                case 'f' -> {
                    p += 5;
                    return Boolean.FALSE;
                }
                case 'n' -> {
                    p += 4;
                    return null;
                }
                default -> {
                    int b = p;
                    while (p < s.length() && "+-0123456789.eE".indexOf(s.charAt(p)) >= 0) {
                        p++;
                    }
                    String n = s.substring(b, p);
                    if (n.matches("-?\\d+")) {
                        return Integer.valueOf(n);
                    }
                    return Double.valueOf(n);
                }
            }
        }

        private void expect(char c) {
            if (s.charAt(p) != c) {
                throw new IllegalArgumentException("expected '" + c + "' at " + p);
            }
            p++;
        }

        private String string() {
            expect('"');
            StringBuilder b = new StringBuilder();
            while (true) {
                char c = s.charAt(p++);
                if (c == '"') {
                    return b.toString();
                }
                if (c == '\\') {
                    char e = s.charAt(p++);
                    switch (e) {
                        case 'n' -> b.append('\n');
                        case 't' -> b.append('\t');
                        case 'r' -> b.append('\r');
                        case 'b' -> b.append('\b');
                        case 'f' -> b.append('\f');
                        case 'u' -> {
                            b.append((char) Integer.parseInt(s.substring(p, p + 4), 16));
                            p += 4;
                        }
                        default -> b.append(e);
                    }
                } else {
                    b.append(c);
                }
            }
        }
    }
}
