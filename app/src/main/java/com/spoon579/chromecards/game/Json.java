package com.spoon579.chromecards.game;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Just enough JSON writing for the messages sent to the TV and phones. */
final class Json {

    private Json() {
    }

    /** Builds a map from alternating keys and values. */
    static Map<String, Object> obj(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
        return map;
    }

    static String write(Object value) {
        StringBuilder sb = new StringBuilder();
        write(sb, value);
        return sb.toString();
    }

    private static void write(StringBuilder sb, Object value) {
        if (value == null || value instanceof Number || value instanceof Boolean) {
            sb.append(value);
        } else if (value instanceof Map) {
            char sep = '{';
            for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                sb.append(sep);
                string(sb, e.getKey().toString());
                sb.append(':');
                write(sb, e.getValue());
                sep = ',';
            }
            if (sep == '{') sb.append('{');
            sb.append('}');
        } else if (value instanceof List) {
            char sep = '[';
            for (Object o : (List<?>) value) {
                sb.append(sep);
                write(sb, o);
                sep = ',';
            }
            if (sep == '[') sb.append('[');
            sb.append(']');
        } else {
            string(sb, value.toString());
        }
    }

    private static void string(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c < 0x20 || c > 0x7e) sb.append(String.format("\\u%04x", (int) c));
            else sb.append(c);
        }
        sb.append('"');
    }
}
