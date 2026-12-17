package com.balni.r08ring.spp;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 값이 문자열·숫자·참/거짓뿐인 <b>평평한</b> JSON 객체 하나를 읽고 쓴다.
 *
 * <p>안드로이드의 {@code org.json} 은 순수 JVM 단위 테스트에서 껍데기만 돌려주므로, 양쪽 앱이
 * 같은 코드를 쓰고 그 코드를 그대로 테스트할 수 있도록 필요한 만큼만 직접 구현했다.
 * 중첩 객체·배열은 프로토콜에서 쓰지 않으므로 만나면 잘못된 줄로 본다(null).</p>
 */
public final class FlatJson {

    private static final Pattern NUMBER =
            Pattern.compile("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][-+]?[0-9]+)?");

    private FlatJson() {
    }

    /** 키 순서를 지키며 한 줄 JSON 으로 쓴다. null 값은 넣지 않는다. */
    public static String write(Map<String, ?> fields) {
        StringBuilder out = new StringBuilder(96);
        out.append('{');
        boolean first = true;
        for (Map.Entry<String, ?> entry : fields.entrySet()) {
            Object value = entry.getValue();
            if (value == null) {
                continue;
            }
            if (!first) {
                out.append(',');
            }
            first = false;
            quote(out, entry.getKey());
            out.append(':');
            if (value instanceof Boolean || value instanceof Number) {
                out.append(value.toString());
            } else {
                quote(out, String.valueOf(value));
            }
        }
        out.append('}');
        return out.toString();
    }

    /** 한 줄 JSON 을 읽는다. 형식이 어긋나면 null. */
    public static Map<String, Object> read(String line) {
        if (line == null) {
            return null;
        }
        String text = line.trim();
        int length = text.length();
        if (length < 2 || length > SppProto.MAX_LINE) {
            return null;
        }
        if (text.charAt(0) != '{' || text.charAt(length - 1) != '}') {
            return null;
        }
        int end = length - 1;
        Map<String, Object> out = new LinkedHashMap<>();
        int index = 1;
        while (true) {
            index = skipSpace(text, index, end);
            if (index >= end) {
                return out;
            }
            if (text.charAt(index) != '"') {
                return null;
            }
            int[] cursor = {index};
            String key = readString(text, cursor, end);
            if (key == null) {
                return null;
            }
            index = skipSpace(text, cursor[0], end);
            if (index >= end || text.charAt(index) != ':') {
                return null;
            }
            index = skipSpace(text, index + 1, end);
            if (index >= end) {
                return null;
            }
            char start = text.charAt(index);
            Object value;
            if (start == '"') {
                int[] stringCursor = {index};
                String string = readString(text, stringCursor, end);
                if (string == null) {
                    return null;
                }
                value = string;
                index = skipSpace(text, stringCursor[0], end);
            } else if (start == 't' || start == 'f' || start == 'n') {
                String literal = literalAt(text, index, end);
                if ("true".equals(literal)) {
                    value = Boolean.TRUE;
                } else if ("false".equals(literal)) {
                    value = Boolean.FALSE;
                } else if ("null".equals(literal)) {
                    value = null;
                } else {
                    return null;
                }
                index = skipSpace(text, index + literal.length(), end);
            } else if (start == '{' || start == '[') {
                return null;
            } else {
                int numberStart = index;
                while (index < end && ",} \t\r\n".indexOf(text.charAt(index)) < 0) {
                    index++;
                }
                String number = text.substring(numberStart, index);
                if (!NUMBER.matcher(number).matches()) {
                    return null;
                }
                value = number.indexOf('.') >= 0 || number.indexOf('e') >= 0 || number.indexOf('E') >= 0
                        ? (Object) Double.valueOf(number)
                        : (Object) Long.valueOf(number);
                index = skipSpace(text, index, end);
            }
            out.put(key, value);
            if (index >= end) {
                return out;
            }
            if (text.charAt(index) != ',') {
                return null;
            }
            index++;
        }
    }

    private static String literalAt(String text, int index, int end) {
        for (String literal : new String[]{"true", "false", "null"}) {
            if (index + literal.length() <= end && text.startsWith(literal, index)) {
                return literal;
            }
        }
        return null;
    }

    private static int skipSpace(String text, int index, int end) {
        while (index < end) {
            char c = text.charAt(index);
            if (c != ' ' && c != '\t' && c != '\r' && c != '\n') {
                break;
            }
            index++;
        }
        return index;
    }

    /** {@code cursor[0]} 는 여는 따옴표 위치. 끝나면 닫는 따옴표 다음 위치로 옮긴다. */
    private static String readString(String text, int[] cursor, int end) {
        int index = cursor[0];
        if (index >= end || text.charAt(index) != '"') {
            return null;
        }
        index++;
        StringBuilder out = new StringBuilder(32);
        while (index < end) {
            char c = text.charAt(index++);
            if (c == '"') {
                cursor[0] = index;
                return out.toString();
            }
            if (c != '\\') {
                if (c < 0x20) {
                    return null;
                }
                out.append(c);
                continue;
            }
            if (index >= end) {
                return null;
            }
            char escape = text.charAt(index++);
            switch (escape) {
                case '"':
                    out.append('"');
                    break;
                case '\\':
                    out.append('\\');
                    break;
                case '/':
                    out.append('/');
                    break;
                case 'b':
                    out.append('\b');
                    break;
                case 'f':
                    out.append('\f');
                    break;
                case 'n':
                    out.append('\n');
                    break;
                case 'r':
                    out.append('\r');
                    break;
                case 't':
                    out.append('\t');
                    break;
                case 'u':
                    if (index + 4 > end) {
                        return null;
                    }
                    try {
                        out.append((char) Integer.parseInt(text.substring(index, index + 4), 16));
                    } catch (NumberFormatException exception) {
                        return null;
                    }
                    index += 4;
                    break;
                default:
                    return null;
            }
        }
        return null;
    }

    private static void quote(StringBuilder out, String text) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"':
                    out.append("\\\"");
                    break;
                case '\\':
                    out.append("\\\\");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                case '\b':
                    out.append("\\b");
                    break;
                case '\f':
                    out.append("\\f");
                    break;
                default:
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        out.append('"');
    }
}
