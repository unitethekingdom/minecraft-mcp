package minecraftmcp;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

final class Json {
    private static final int MAX_DEPTH = 64;

    private final String input;
    private int pos;

    private Json(String input) {
        this.input = input;
    }

    static Object parse(String input) {
        Json parser = new Json(input);
        parser.skipWs();
        Object value = parser.readValue(0);
        parser.skipWs();
        if (parser.pos != parser.input.length()) {
            throw new IllegalArgumentException("Trailing characters at position " + parser.pos);
        }
        return value;
    }

    static String stringify(Object value) {
        StringBuilder out = new StringBuilder(128);
        writeValue(out, value);
        return out.toString();
    }

    private void skipWs() {
        while (pos < input.length()) {
            char c = input.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                pos++;
            } else {
                break;
            }
        }
    }

    private Object readValue(int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("JSON nesting too deep");
        }
        if (pos >= input.length()) {
            throw new IllegalArgumentException("Unexpected end of JSON");
        }
        return switch (input.charAt(pos)) {
            case '{' -> readObject(depth + 1);
            case '[' -> readArray(depth + 1);
            case '"' -> readString();
            case 't' -> readLiteral("true", Boolean.TRUE);
            case 'f' -> readLiteral("false", Boolean.FALSE);
            case 'n' -> readLiteral("null", null);
            default -> readNumber();
        };
    }

    private Map<String, Object> readObject(int depth) {
        pos++; // '{'
        Map<String, Object> map = new LinkedHashMap<>();
        skipWs();
        if (peek('}')) {
            pos++;
            return map;
        }
        while (true) {
            skipWs();
            if (!peek('"')) {
                throw new IllegalArgumentException("Expected string key at position " + pos);
            }
            String key = readString();
            skipWs();
            expect(':');
            skipWs();
            map.put(key, readValue(depth));
            skipWs();
            if (peek('}')) {
                pos++;
                return map;
            }
            expect(',');
        }
    }

    private ArrayList<Object> readArray(int depth) {
        pos++; // '['
        ArrayList<Object> list = new ArrayList<>();
        skipWs();
        if (peek(']')) {
            pos++;
            return list;
        }
        while (true) {
            skipWs();
            list.add(readValue(depth));
            skipWs();
            if (peek(']')) {
                pos++;
                return list;
            }
            expect(',');
        }
    }

    private String readString() {
        expect('"');
        StringBuilder sb = new StringBuilder();
        while (pos < input.length()) {
            char c = input.charAt(pos++);
            if (c == '"') {
                return sb.toString();
            }
            if (c < 0x20) {
                throw new IllegalArgumentException("Unescaped control character in string");
            }
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            if (pos >= input.length()) {
                throw new IllegalArgumentException("Incomplete escape sequence");
            }
            char esc = input.charAt(pos++);
            switch (esc) {
                case '"' -> sb.append('"');
                case '\\' -> sb.append('\\');
                case '/' -> sb.append('/');
                case 'b' -> sb.append('\b');
                case 'f' -> sb.append('\f');
                case 'n' -> sb.append('\n');
                case 'r' -> sb.append('\r');
                case 't' -> sb.append('\t');
                case 'u' -> {
                    if (pos + 4 > input.length()) {
                        throw new IllegalArgumentException("Incomplete unicode escape");
                    }
                    int code = 0;
                    for (int i = 0; i < 4; i++) {
                        int d = Character.digit(input.charAt(pos + i), 16);
                        if (d < 0) {
                            throw new IllegalArgumentException("Invalid unicode escape");
                        }
                        code = (code << 4) | d;
                    }
                    pos += 4;
                    sb.append((char) code);
                }
                default -> throw new IllegalArgumentException("Invalid escape: \\" + esc);
            }
        }
        throw new IllegalArgumentException("Unterminated string");
    }

    private Object readLiteral(String literal, Object value) {
        if (!input.startsWith(literal, pos)) {
            throw new IllegalArgumentException("Invalid token at position " + pos);
        }
        pos += literal.length();
        return value;
    }

    private Number readNumber() {
        int start = pos;
        if (peek('-')) {
            pos++;
        }
        if (pos >= input.length()) {
            throw new IllegalArgumentException("Invalid number at position " + start);
        }
        char first = input.charAt(pos);
        if (first == '0') {
            pos++;
        } else if (first >= '1' && first <= '9') {
            pos++;
            while (pos < input.length() && isDigit(input.charAt(pos))) {
                pos++;
            }
        } else {
            throw new IllegalArgumentException("Invalid number at position " + start);
        }
        boolean isFloat = false;
        if (peek('.')) {
            isFloat = true;
            pos++;
            if (pos >= input.length() || !isDigit(input.charAt(pos))) {
                throw new IllegalArgumentException("Invalid fraction at position " + pos);
            }
            while (pos < input.length() && isDigit(input.charAt(pos))) {
                pos++;
            }
        }
        if (peek('e') || peek('E')) {
            isFloat = true;
            pos++;
            if (peek('+') || peek('-')) {
                pos++;
            }
            if (pos >= input.length() || !isDigit(input.charAt(pos))) {
                throw new IllegalArgumentException("Invalid exponent at position " + pos);
            }
            while (pos < input.length() && isDigit(input.charAt(pos))) {
                pos++;
            }
        }
        String text = input.substring(start, pos);
        if (!isFloat) {
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException ignored) {
                return new BigDecimal(text);
            }
        }
        double value = Double.parseDouble(text);
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Number out of range");
        }
        return value;
    }

    private boolean peek(char c) {
        return pos < input.length() && input.charAt(pos) == c;
    }

    private void expect(char c) {
        if (!peek(c)) {
            throw new IllegalArgumentException("Expected '" + c + "' at position " + pos);
        }
        pos++;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static void writeValue(StringBuilder out, Object value) {
        if (value == null) {
            out.append("null");
        } else if (value instanceof Boolean b) {
            out.append(b ? "true" : "false");
        } else if (value instanceof Number n) {
            if (n instanceof Double d && !Double.isFinite(d)) {
                throw new IllegalArgumentException("Non-finite double");
            }
            if (n instanceof Float f && !Float.isFinite(f)) {
                throw new IllegalArgumentException("Non-finite float");
            }
            out.append(n);
        } else if (value instanceof String s) {
            writeString(out, s);
        } else if (value instanceof Map<?, ?> map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                writeString(out, String.valueOf(entry.getKey()));
                out.append(':');
                writeValue(out, entry.getValue());
            }
            out.append('}');
        } else if (value instanceof Collection<?> list) {
            out.append('[');
            boolean first = true;
            for (Object item : list) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                writeValue(out, item);
            }
            out.append(']');
        } else {
            throw new IllegalArgumentException("Unsupported JSON type: " + value.getClass().getName());
        }
    }

    private static void writeString(StringBuilder out, String s) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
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
}
