package fr.eloane.banshee.extract;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON writer with a fixed layout ({@code indent=N}
 * separators {@code ","}/{@code ": "}, ASCII escapes, shortest float repr, insertion order kept).
 *
 * <p>Values: {@link Map} (use {@link LinkedHashMap} or {@link #obj}), {@link List} / arrays of int,
 * {@link String}, {@link Integer}/{@link Long}, {@link Double}/{@link Float}, {@link Boolean}, {@code null}.
 */
public final class PyJson {

    private PyJson() {
    }

    /** Ordered map from alternating key/value arguments: {@code obj("a", 1, "b", 2)}. */
    public static Map<String, Object> obj(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    public static List<Object> list(Object... v) {
        return new ArrayList<>(Arrays.asList(v));
    }

    /** {@code json.dumps(o, indent=indent)}; indent {@code null} = compact ({@code ", "}, {@code ": "}). */
    public static String dumps(Object o, Integer indent) {
        StringBuilder sb = new StringBuilder();
        write(sb, o, indent, 0);
        return sb.toString();
    }

    public static void dump(Object o, Path f, Integer indent) {
        Ctx.writeText(f, dumps(o, indent));
    }

    private static void nl(StringBuilder sb, Integer indent, int level) {
        sb.append('\n');
        sb.append(" ".repeat(indent * level));
    }

    private static void write(StringBuilder sb, Object o, Integer indent, int level) {
        if (o == null) {
            sb.append("null");
        } else if (o instanceof String s) {
            str(sb, s);
        } else if (o instanceof Boolean b) {
            sb.append(b ? "true" : "false");
        } else if (o instanceof Double || o instanceof Float) {
            sb.append(floatRepr(((Number) o).doubleValue()));
        } else if (o instanceof Number n) {
            sb.append(n.longValue());
        } else if (o instanceof Map<?, ?> m) {
            if (m.isEmpty()) {
                sb.append("{}");
                return;
            }
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (!first) {
                    sb.append(indent == null ? ", " : ",");
                }
                first = false;
                if (indent != null) {
                    nl(sb, indent, level + 1);
                }
                Object k = e.getKey();
                str(sb, k instanceof String ks ? ks : keyString(k));
                sb.append(": ");
                write(sb, e.getValue(), indent, level + 1);
            }
            if (indent != null) {
                nl(sb, indent, level);
            }
            sb.append('}');
        } else if (o instanceof int[] a) {
            List<Object> l = new ArrayList<>(a.length);
            for (int v : a) {
                l.add(v);
            }
            write(sb, l, indent, level);
        } else if (o instanceof Object[] a) {
            write(sb, Arrays.asList(a), indent, level);
        } else if (o instanceof Iterable<?> it) {
            List<Object> l = new ArrayList<>();
            it.forEach(l::add);
            if (l.isEmpty()) {
                sb.append("[]");
                return;
            }
            sb.append('[');
            boolean first = true;
            for (Object v : l) {
                if (!first) {
                    sb.append(indent == null ? ", " : ",");
                }
                first = false;
                if (indent != null) {
                    nl(sb, indent, level + 1);
                }
                write(sb, v, indent, level + 1);
            }
            if (indent != null) {
                nl(sb, indent, level);
            }
            sb.append(']');
        } else {
            throw new IllegalArgumentException("not JSON serialisable: " + o.getClass());
        }
    }

    /** int / float / bool / null keys become strings. */
    private static String keyString(Object k) {
        if (k == null) {
            return "null";
        }
        if (k instanceof Boolean b) {
            return b ? "true" : "false";
        }
        if (k instanceof Double || k instanceof Float) {
            return floatRepr(((Number) k).doubleValue());
        }
        return k.toString();
    }

    private static void str(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20 || c > 0x7e) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }

    /** Float text: shortest round-trip digits, exponent form below 1e-4 or from 1e16. */
    public static String floatRepr(double d) {
        if (Double.isNaN(d)) {
            return "NaN";
        }
        if (Double.isInfinite(d)) {
            return d > 0 ? "Infinity" : "-Infinity";
        }
        if (d == 0) {
            return (1 / d < 0) ? "-0.0" : "0.0";
        }
        // Java 19+ Double.toString gives the shortest round-trip digits
        BigDecimal bd = new BigDecimal(Double.toString(d)).stripTrailingZeros();
        String digits = bd.unscaledValue().abs().toString();
        int exp = digits.length() - 1 - bd.scale();     // decimal exponent of the first digit
        String sign = d < 0 ? "-" : "";
        if (exp < -4 || exp >= 16) {
            String mant = digits.length() == 1 ? digits : digits.charAt(0) + "." + digits.substring(1);
            return sign + mant + "e" + (exp < 0 ? "-" : "+") + (Math.abs(exp) < 10 ? "0" : "") + Math.abs(exp);
        }
        String plain;
        if (exp < 0) {
            plain = "0." + "0".repeat(-exp - 1) + digits;
        } else if (digits.length() <= exp + 1) {
            plain = digits + "0".repeat(exp + 1 - digits.length()) + ".0";
        } else {
            plain = digits.substring(0, exp + 1) + "." + digits.substring(exp + 1);
        }
        return sign + plain;
    }
}
