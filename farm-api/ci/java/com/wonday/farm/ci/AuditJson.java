package com.wonday.farm.ci;

import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;

final class AuditJson {
    private AuditJson() { }
    static String encode(Object value) {
        if (value instanceof Map<?, ?> map) return map.entrySet().stream()
            .map(e -> encode(e.getKey().toString()) + ":" + encode(e.getValue())).collect(Collectors.joining(",", "{", "}"));
        if (value instanceof Collection<?> list) return list.stream().map(AuditJson::encode).collect(Collectors.joining(",", "[", "]"));
        if (value instanceof Boolean || value instanceof Number) return value.toString();
        StringBuilder result = new StringBuilder("\"");
        for (char c : String.valueOf(value).toCharArray()) {
            if (c == '"' || c == '\\') result.append('\\').append(c);
            else if (c < 0x20 || Character.isSurrogate(c)) result.append(String.format("\\u%04x", (int) c));
            else result.append(c);
        }
        return result.append('"').toString();
    }
}
