package io.joshuasalcedo.accounting.infrastructure.jdbc;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * The little JSON the generated repositories keep snapshots in: a tree of maps, lists, text, numbers, booleans and
 * nulls, written and read without any library. Amounts are kept as text, so their scale is kept exactly ("1000.00"
 * stays 1000.00); dates and instants as ISO text; enums by name.
 */
public final class Json {

    private Json() {
    }

    // ---------------------------------------------------------------------------------------------- plain values in

    public static Object of(String v) { return v; }
    public static Object of(UUID v) { return v == null ? null : v.toString(); }
    public static Object of(BigDecimal v) { return v == null ? null : v.toPlainString(); }
    public static Object of(LocalDate v) { return v == null ? null : v.toString(); }
    public static Object of(Instant v) { return v == null ? null : v.toString(); }
    public static Object of(Enum<?> v) { return v == null ? null : v.name(); }
    public static Object of(Number v) { return v == null ? null : new BigDecimal(v.toString()); }
    public static Object of(Boolean v) { return v; }

    /** A list or set, each item turned into the tree by {@code item}. */
    public static <T> Object list(Collection<T> values, Function<T, Object> item) {
        if (values == null) {
            return null;
        }
        List<Object> out = new ArrayList<>(values.size());
        values.forEach(v -> out.add(item.apply(v)));
        return out;
    }

    /** A map with text keys, each value turned into the tree by {@code value}. */
    public static <V> Object map(Map<String, V> values, Function<V, Object> value) {
        if (values == null) {
            return null;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        values.forEach((k, v) -> out.put(k, value.apply(v)));
        return out;
    }

    // ---------------------------------------------------------------------------------------------- plain values out

    public static String text(Object o) { return o == null ? null : (String) o; }
    public static UUID uuid(Object o) { return o == null ? null : UUID.fromString((String) o); }
    public static BigDecimal decimal(Object o) { return o == null ? null : new BigDecimal(o.toString()); }
    public static LocalDate date(Object o) { return o == null ? null : LocalDate.parse((String) o); }
    public static Instant instant(Object o) { return o == null ? null : Instant.parse((String) o); }

    public static <E extends Enum<E>> E enumValue(Class<E> type, Object o) {
        return o == null ? null : Enum.valueOf(type, (String) o);
    }

    public static int intValue(Object o) { return ((BigDecimal) required(o)).intValueExact(); }
    public static long longValue(Object o) { return ((BigDecimal) required(o)).longValueExact(); }
    public static boolean booleanValue(Object o) { return (Boolean) required(o); }
    public static Integer boxedInt(Object o) { return o == null ? null : intValue(o); }
    public static Long boxedLong(Object o) { return o == null ? null : longValue(o); }
    public static Boolean boxedBoolean(Object o) { return o == null ? null : (Boolean) o; }

    public static <T> List<T> toList(Object o, Function<Object, T> item) {
        if (o == null) {
            return null;
        }
        List<T> out = new ArrayList<>();
        ((List<?>) o).forEach(x -> out.add(item.apply(x)));
        return Collections.unmodifiableList(out);
    }

    public static <T> Set<T> toSet(Object o, Function<Object, T> item) {
        if (o == null) {
            return null;
        }
        Set<T> out = new LinkedHashSet<>();
        ((List<?>) o).forEach(x -> out.add(item.apply(x)));
        return Collections.unmodifiableSet(out);
    }

    public static <V> Map<String, V> toMap(Object o, Function<Object, V> value) {
        if (o == null) {
            return null;
        }
        Map<String, V> out = new LinkedHashMap<>();
        ((Map<?, ?>) o).forEach((k, v) -> out.put((String) k, value.apply(v)));
        return Collections.unmodifiableMap(out);
    }

    private static Object required(Object o) {
        if (o == null) {
            throw new IllegalArgumentException("A stored value is missing");
        }
        return o;
    }

    // ---------------------------------------------------------------------------------------------- writing

    /** The tree as JSON text. */
    public static String write(Object tree) {
        StringBuilder out = new StringBuilder();
        write(tree, out);
        return out.toString();
    }

    private static void write(Object v, StringBuilder out) {
        switch (v) {
            case null -> out.append("null");
            case String s -> string(s, out);
            case Boolean b -> out.append(b);
            case BigDecimal d -> out.append(d.toPlainString());
            case Number n -> out.append(new BigDecimal(n.toString()).toPlainString());
            case Map<?, ?> m -> {
                out.append('{');
                boolean first = true;
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    if (!first) {
                        out.append(',');
                    }
                    first = false;
                    string((String) e.getKey(), out);
                    out.append(':');
                    write(e.getValue(), out);
                }
                out.append('}');
            }
            case Collection<?> c -> {
                out.append('[');
                boolean first = true;
                for (Object item : c) {
                    if (!first) {
                        out.append(',');
                    }
                    first = false;
                    write(item, out);
                }
                out.append(']');
            }
            default -> throw new IllegalArgumentException("Not a JSON value: " + v.getClass());
        }
    }

    private static void string(String s, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }

    // ---------------------------------------------------------------------------------------------- reading

    /** JSON text as a tree: maps (in order), lists, text, numbers (as BigDecimal), booleans and nulls. */
    public static Object parse(String text) {
        Reader r = new Reader(text);
        Object value = r.value();
        r.space();
        if (r.at < text.length()) {
            throw r.error("text after the value");
        }
        return value;
    }

    private static final class Reader {
        final String text;
        int at;

        Reader(String text) {
            this.text = text;
        }

        Object value() {
            space();
            if (at >= text.length()) {
                throw error("a value");
            }
            char c = text.charAt(at);
            return switch (c) {
                case '{' -> object();
                case '[' -> array();
                case '"' -> string();
                case 't' -> literal("true", Boolean.TRUE);
                case 'f' -> literal("false", Boolean.FALSE);
                case 'n' -> literal("null", null);
                default -> number();
            };
        }

        Map<String, Object> object() {
            Map<String, Object> m = new LinkedHashMap<>();
            at++;
            space();
            if (peek() == '}') {
                at++;
                return m;
            }
            while (true) {
                space();
                String key = string();
                space();
                expect(':');
                m.put(key, value());
                space();
                if (peek() == ',') {
                    at++;
                    continue;
                }
                expect('}');
                return m;
            }
        }

        List<Object> array() {
            List<Object> list = new ArrayList<>();
            at++;
            space();
            if (peek() == ']') {
                at++;
                return list;
            }
            while (true) {
                list.add(value());
                space();
                if (peek() == ',') {
                    at++;
                    continue;
                }
                expect(']');
                return list;
            }
        }

        String string() {
            expect('"');
            StringBuilder s = new StringBuilder();
            while (true) {
                if (at >= text.length()) {
                    throw error("the end of the text");
                }
                char c = text.charAt(at++);
                if (c == '"') {
                    return s.toString();
                }
                if (c != '\\') {
                    s.append(c);
                    continue;
                }
                char e = text.charAt(at++);
                switch (e) {
                    case '"', '\\', '/' -> s.append(e);
                    case 'n' -> s.append('\n');
                    case 'r' -> s.append('\r');
                    case 't' -> s.append('\t');
                    case 'b' -> s.append('\b');
                    case 'f' -> s.append('\f');
                    case 'u' -> {
                        s.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
                        at += 4;
                    }
                    default -> throw error("an escape");
                }
            }
        }

        BigDecimal number() {
            int start = at;
            while (at < text.length() && "+-0123456789.eE".indexOf(text.charAt(at)) >= 0) {
                at++;
            }
            if (start == at) {
                throw error("a value");
            }
            return new BigDecimal(text.substring(start, at));
        }

        Object literal(String word, Object value) {
            if (!text.startsWith(word, at)) {
                throw error(word);
            }
            at += word.length();
            return value;
        }

        void space() {
            while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
                at++;
            }
        }

        char peek() {
            return at < text.length() ? text.charAt(at) : '\0';
        }

        void expect(char c) {
            if (peek() != c) {
                throw error("'" + c + "'");
            }
            at++;
        }

        IllegalArgumentException error(String expected) {
            return new IllegalArgumentException("Stored JSON is not readable at " + at + ": expected " + expected);
        }
    }
}
