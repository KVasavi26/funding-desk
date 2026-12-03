package desk;

import java.util.*;

final class Json {
    static String encode(Object v) {
        if (v == null) return "null";
        if (v instanceof Number || v instanceof Boolean) return v.toString();
        if (v instanceof Map<?,?> m) {
            var out = new StringJoiner(",", "{", "}");
            m.forEach((k,val) -> out.add(encode(k.toString()) + ":" + encode(val)));
            return out.toString();
        }
        if (v instanceof Iterable<?> items) {
            var out = new StringJoiner(",", "[", "]");
            items.forEach(item -> out.add(encode(item)));
            return out.toString();
        }
        var out = new StringBuilder("\"");
        for (char ch : v.toString().toCharArray()) {
            if (ch == '"' || ch == '\\') out.append('\\').append(ch);
            else if (ch < 32) out.append(String.format("\\u%04x", (int)ch));
            else out.append(ch);
        }
        return out.append('"').toString();
    }
}
