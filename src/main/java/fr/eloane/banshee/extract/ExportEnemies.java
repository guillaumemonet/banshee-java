package fr.eloane.banshee.extract;

import fr.eloane.kit.display.image.Png;
import fr.eloane.kit.display.image.Picture;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Exports the enemy waves of every level. 
 *
 * <p>Per level, in {@code assets/levels/<level>/}:
 * <ul>
 *   <li>{@code <level>_enemies.json}: spawn list, decoded type scripts (with frame sprites resolved against
 *       {@code assets/sprites/<level>_enemies/<level>_enemies.json}) and the native sub-op descriptions
 *       ({@code json.dump(indent=1)} layout);</li>
 *   <li>{@code <level>_enemies.txt}: readable listing;</li>
 *   <li>{@code <level>.tmx}: object layer {@code enemies} (id 2) appended before {@code </map>} (an existing one
 *       is removed first), {@code nextobjectid} / {@code nextlayerid} updated.</li>
 * </ul>
 * Inputs from earlier steps: the sprite sets (export_all) and {@code <level>_info.json}, {@code _map_full.png},
 * {@code .tmx} (export_levels).
 *
 */
public final class ExportEnemies {

    private ExportEnemies() {
    }

    static final String[][] LEVELS = {{"level1", "disk2/level1f"}, {"level2", "disk3/level2f"},
        {"level3", "disk4/level3f"}, {"level4", "disk4/level4f"}, {"boss", "disk1/bossf"}};

    public static void main(String[] a) {
        run(Ctx.ofRoot(Path.of(a[0])));
    }

    public static void run(Ctx c) {
        for (String[] lv : LEVELS) {
            exportLevel(c, lv[0], lv[1]);
        }
    }

    @SuppressWarnings("unchecked")
    private static Object readJson(Path f) {
        return new Enemies.Json(new String(Ctx.read(f), StandardCharsets.UTF_8)).value();
    }

    /** frame block = [n, i0..in]: n+1 sprite numbers (1-based); bit 15 set = number read from an enemy field. */
    private static List<Object> frameSprites(List<Integer> block, String spriteSet, Map<Integer, Map<String, Object>> meta) {
        List<Object> out = new ArrayList<>();
        if (block.isEmpty() || block.get(0) < 0) {
            return out;
        }
        for (int v : block.subList(1, block.size())) {
            int w = v & 0xffff;
            if ((w & 0x8000) != 0) {
                out.add(PyJson.obj("dynamic", "self[0x" + Integer.toHexString(w & 0x7fff) + "]",
                        "note", "value - 1 = sprite id (bit 14 ignored)"));
            } else {
                Map<String, Object> m = meta.get(w - 1);
                out.add(PyJson.obj("sprite_id", w - 1, "file", m != null ? "sprites/" + spriteSet + "/" + m.get("file") : null));
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> scriptList(Map<Integer, Map<String, Object>> instrs, String spriteSet,
                                           Map<Integer, Map<String, Object>> meta) {
        List<Object> out = new ArrayList<>();
        for (Map.Entry<Integer, Map<String, Object>> e : new TreeMap<>(instrs).entrySet()) {
            Map<String, Object> i = new LinkedHashMap<>();
            i.put("offset", e.getKey());
            i.putAll(e.getValue());
            if ("frame".equals(i.get("op"))) {
                i.put("sprites", frameSprites((List<Integer>) ((List<Object>) i.get("args")).get(1), spriteSet, meta));
            }
            out.add(i);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    static void exportLevel(Ctx c, String name, String f) {
        String spriteSet = name + "_enemies";
        Path spriteDir = c.assets().resolve("sprites").resolve(spriteSet);
        Map<Integer, Map<String, Object>> meta = new HashMap<>();
        for (Object o : (List<Object>) readJson(spriteDir.resolve(spriteSet + ".json"))) {
            Map<String, Object> m = (Map<String, Object>) o;
            meta.put((Integer) m.get("id"), m);
        }
        byte[] d = c.unpacked(f);
        Enemies.Level L = Enemies.decodeLevel(d);
        Path od = c.mk("levels", name);
        Map<String, Object> info = (Map<String, Object>) readJson(od.resolve(name + "_info.json"));
        int levelH = (Integer) info.get("height_tiles") * 16;

        List<Map<String, Object>> spawns = new ArrayList<>();
        for (Enemies.Spawn s : L.spawns()) {
            spawns.add(PyJson.obj("index", s.index(), "trigger", s.trigger(), "type", s.type(), "x", s.x(), "y", s.y(),
                    "map_px_x", s.x(), "map_px_y", levelH - s.y(),
                    "energy", s.energy(), "layer", s.frontList() ? "air" : "ground",
                    "clip_relative", s.clipRelative(), "bonus", s.bonus(), "raw_flags", "0x" + Enemies.pyHex(s.flags(), 4)));
        }

        Map<String, Object> types = new LinkedHashMap<>();
        TreeSet<String> usedOps = new TreeSet<>();
        for (Map.Entry<Integer, Enemies.TypeDef> e : L.types().entrySet()) {
            int t = e.getKey();
            Enemies.TypeDef td = e.getValue();
            boolean spawned = false;
            for (Enemies.Spawn s : L.spawns()) {
                spawned |= s.type() == t;
            }
            Map<String, Object> scripts = new LinkedHashMap<>();
            for (Map.Entry<String, Map<Integer, Map<String, Object>>> se : td.scripts.entrySet()) {
                String k = se.getKey();
                scripts.put(k, PyJson.obj("entry", td.entry(k) + (k.equals("death_script") ? 2 : 0),
                        "code", scriptList(se.getValue(), spriteSet, meta)));
                for (Map<String, Object> ins : se.getValue().values()) {
                    usedOps.add((String) ins.get("op"));
                }
            }
            types.put(String.valueOf(t), PyJson.obj(
                    "type", t, "flags", "0x" + Enemies.pyHex(td.flags, 4), "target_priority", td.targetPriority,
                    "clip_x", td.clipX, "clip_y", td.clipY,
                    "death_flags", td.deathScript != null ? "0x" + Enemies.pyHex(td.deathFlags, 4) : null,
                    "spawned_by_level", spawned, "children", td.children, "scripts", scripts));
        }

        Map<String, Object> nativeOps = new LinkedHashMap<>();
        for (Map.Entry<Integer, Map<String, Object>> e : Enemies.NATIVE_INFO.entrySet()) {
            Map<String, Object> v = new LinkedHashMap<>(e.getValue());
            v.put("used", usedOps.contains("native_" + e.getKey() + "_" + e.getValue().get("name")));
            nativeOps.put(String.valueOf(e.getKey()), v);
        }

        Map<String, Object> doc = PyJson.obj(
                "level", name,
                "source", f,
                "coordinates", PyJson.obj(
                        "x", "pixels, 0..383 across the 24-tile map (visible window ~8..376, scrolls with the players)",
                        "y", "world pixels measured UP from the bottom of the level map; map_px_y = map height - y "
                                + "(row 0 of *_map_full.png = top)",
                        "trigger", "the enemy is created when the scroll position reaches this value "
                                + "(scroll = world y of the bottom of the screen; new enemies appear ~280 px above, "
                                + "i.e. just off the top edge)"),
                "script_units", PyJson.obj(
                        "velocity", "1/256 pixel per tick (50 Hz), y positive = up the level",
                        "durations", "ticks; 9999 = forever",
                        "refs", "self[0xNN] = field of this enemy object, player[0xNN] = targeted player object, "
                                + "glob[0xNN] = game global (base 0x723dc)",
                        "jumps", "@NNNN = offset from the script base (header +0x12)"),
                "spawn_count", spawns.size(), "spawns", spawns, "types", types,
                "native_ops", nativeOps);
        PyJson.dump(doc, od.resolve(name + "_enemies.json"), 1);

        // human-readable listing
        List<String> lines = new ArrayList<>();
        lines.add(String.format("# %s enemy waves (%d spawns, %d enemy types)", name, spawns.size(), types.size()));
        lines.add("");
        lines.add("## spawn list: trigger  x  y  type  energy  layer  bonus");
        for (Map<String, Object> s : spawns) {
            lines.add(String.format("%6d %5d %6d  type%-4d %4d  %-6s %d", s.get("trigger"), s.get("x"), s.get("y"),
                    s.get("type"), s.get("energy"), s.get("layer"), s.get("bonus")));
        }
        for (Map.Entry<Integer, Enemies.TypeDef> e : L.types().entrySet()) {
            Enemies.TypeDef td = e.getValue();
            lines.add("");
            lines.add(String.format("## type%d  flags=0x%s priority=%d clip=(%d,%d) children=%s", e.getKey(),
                    Enemies.pyHex(td.flags, 4), td.targetPriority, td.clipX, td.clipY, Enemies.pyStr(td.children)));
            for (Map.Entry<String, Map<Integer, Map<String, Object>>> se : td.scripts.entrySet()) {
                lines.add(" " + se.getKey());
                lines.addAll(Enemies.formatScript(se.getValue()));
            }
        }
        Ctx.writeText(od.resolve(name + "_enemies.txt"), String.join("\n", lines) + "\n");

        System.out.println(name + " spawns " + spawns.size() + " types " + types.size());

        writeTmx(od.resolve(name + ".tmx"), spawns);
    }

    /** Tiled: add/replace an object layer "enemies" in the tmx (one point object per spawn). */
    static void writeTmx(Path tmxPath, List<Map<String, Object>> spawns) {
        // universal newlines on read
        String tmx = new String(Ctx.read(tmxPath), StandardCharsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n');
        tmx = Pattern.compile(" <objectgroup id=\"2\" name=\"enemies\">.*?</objectgroup>\n", Pattern.DOTALL)
                .matcher(tmx).replaceAll("");
        StringBuilder objs = new StringBuilder();
        for (int i = 0; i < spawns.size(); i++) {
            Map<String, Object> s = spawns.get(i);
            StringBuilder props = new StringBuilder();
            for (String[] kv : new String[][]{{"trigger", "trigger"}, {"enemy_type", "type"}, {"energy", "energy"},
                {"layer", "layer"}, {"clip_relative", "clip_relative"}, {"bonus", "bonus"}}) {
                Object v = s.get(kv[1]);
                String typ = v instanceof Integer ? "type=\"int\" " : v instanceof Boolean ? "type=\"bool\" " : "";
                props.append("    <property name=\"").append(kv[0]).append("\" ").append(typ)
                        .append("value=\"").append(v instanceof Boolean b ? (b ? "true" : "false") : v).append("\"/>\n");
            }
            objs.append(String.format("  <object id=\"%d\" name=\"type%d\" type=\"%s\" x=\"%d\" y=\"%d\">\n   <point/>\n"
                    + "   <properties>\n%s   </properties>\n  </object>\n",
                    i + 1, s.get("type"), s.get("layer"), s.get("map_px_x"), s.get("map_px_y"), props));
        }
        String group = " <objectgroup id=\"2\" name=\"enemies\">\n" + objs + " </objectgroup>\n";
        tmx = tmx.replace("</map>", group + "</map>");
        tmx = tmx.replaceAll("nextobjectid=\"\\d+\"", Matcher.quoteReplacement("nextobjectid=\"" + (spawns.size() + 1) + "\""));
        tmx = tmx.replace("nextlayerid=\"2\"", "nextlayerid=\"3\"");
        Ctx.writeText(tmxPath, tmx);
    }
}
