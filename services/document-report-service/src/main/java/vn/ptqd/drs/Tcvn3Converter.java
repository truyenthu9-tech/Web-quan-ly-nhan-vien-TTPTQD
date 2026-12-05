package vn.ptqd.drs;

import java.text.Normalizer;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converts legacy Vietnamese TCVN3 (ABC) text stored in Latin-1/Windows-1252 codepoints
 * into NFC Unicode, while preserving tokens that are already valid Unicode Vietnamese.
 */
final class Tcvn3Converter {
    private static final String SEPARATORS = "\\s.,;:!?()\\[\\]{}/\\\\\"'<>+=*|~`@#$%^&\\-";
    private static final Pattern TOKEN = Pattern.compile("([^" + SEPARATORS + "]+)|([" + SEPARATORS + "]+)");
    private static final Pattern TCVN3_WORD_PATTERNS = Pattern.compile("(?i)(?:[a-z][ãõ][cpt]|[bcdfghklmnpqrstvwx]í[icn]|[bcdfghklmnpqrstvwx]óy$|^dông$|^vô$|^vò$|uú$)");
    private static final Pattern UNICODE_AMBIGUOUS_WORDS = Pattern.compile("(?i)^(?:lê|bùi|thúy|hòa|tuân)$");
    private static final Pattern MULTIPLY = Pattern.compile("^\\d*×\\d*$");

    private static final Map<Character, Character> MAP = Map.ofEntries(
        Map.entry('\u00A1', '\u0102'), // Ă
        Map.entry('\u00A2', '\u00C2'), // Â
        Map.entry('\u00A3', '\u00CA'), // Ê
        Map.entry('\u00A4', '\u00D4'), // Ô
        Map.entry('\u00A5', '\u01A0'), // Ơ
        Map.entry('\u00A6', '\u01AF'), // Ư
        Map.entry('\u00A7', '\u0110'), // Đ
        Map.entry('\u00A8', '\u0103'), // ă
        Map.entry('\u00A9', '\u00E2'), // â
        Map.entry('\u00AA', '\u00EA'), // ê
        Map.entry('\u00AB', '\u00F4'), // ô
        Map.entry('\u00AC', '\u01A1'), // ơ
        Map.entry('\u00AD', '\u01B0'), // ư
        Map.entry('\u00AE', '\u0111'), // đ
        Map.entry('\u00B5', '\u00E0'), // à
        Map.entry('\u00B6', '\u1EA3'), // ả
        Map.entry('\u00B7', '\u00E3'), // ã
        Map.entry('\u00B8', '\u00E1'), // á
        Map.entry('\u00B9', '\u1EA1'), // ạ
        Map.entry('\u00BB', '\u1EB1'), // ằ
        Map.entry('\u00BC', '\u1EB3'), // ẳ
        Map.entry('\u00BD', '\u1EB5'), // ẵ
        Map.entry('\u00BE', '\u1EAF'), // ắ
        Map.entry('\u00C6', '\u1EB7'), // ặ
        Map.entry('\u00C7', '\u1EA7'), // ầ
        Map.entry('\u00C8', '\u1EA9'), // ẩ
        Map.entry('\u00C9', '\u1EAB'), // ẫ
        Map.entry('\u00CA', '\u1EA5'), // ấ
        Map.entry('\u00CB', '\u1EAD'), // ậ
        Map.entry('\u00CC', '\u00E8'), // è
        Map.entry('\u00CE', '\u1EBB'), // ẻ
        Map.entry('\u00CF', '\u1EBD'), // ẽ
        Map.entry('\u00D0', '\u00E9'), // é
        Map.entry('\u00D1', '\u1EB9'), // ẹ
        Map.entry('\u00D2', '\u1EC1'), // ề
        Map.entry('\u00D3', '\u1EC3'), // ể
        Map.entry('\u00D4', '\u1EC5'), // ễ
        Map.entry('\u00D5', '\u1EBF'), // ế
        Map.entry('\u00D6', '\u1EC7'), // ệ
        Map.entry('\u00D7', '\u00EC'), // ì
        Map.entry('\u00D8', '\u1EC9'), // ỉ
        Map.entry('\u00DC', '\u0129'), // ĩ
        Map.entry('\u00DD', '\u00ED'), // í
        Map.entry('\u00DE', '\u1ECB'), // ị
        Map.entry('\u00DF', '\u00F2'), // ò
        Map.entry('\u00E1', '\u1ECF'), // ỏ
        Map.entry('\u00E2', '\u00F5'), // õ
        Map.entry('\u00E3', '\u00F3'), // ó
        Map.entry('\u00E4', '\u1ECD'), // ọ
        Map.entry('\u00E5', '\u1ED3'), // ồ
        Map.entry('\u00E6', '\u1ED5'), // ổ
        Map.entry('\u00E7', '\u1ED7'), // ỗ
        Map.entry('\u00E8', '\u1ED1'), // ố
        Map.entry('\u00E9', '\u1ED9'), // ộ
        Map.entry('\u00EA', '\u1EDD'), // ờ
        Map.entry('\u00EB', '\u1EDF'), // ở
        Map.entry('\u00EC', '\u1EE1'), // ỡ
        Map.entry('\u00ED', '\u1EDB'), // ớ
        Map.entry('\u00EE', '\u1EE3'), // ợ
        Map.entry('\u00EF', '\u00F9'), // ù
        Map.entry('\u00F1', '\u1EE7'), // ủ
        Map.entry('\u00F2', '\u0169'), // ũ
        Map.entry('\u00F3', '\u00FA'), // ú
        Map.entry('\u00F4', '\u1EE5'), // ụ
        Map.entry('\u00F5', '\u1EEB'), // ừ
        Map.entry('\u00F6', '\u1EED'), // ử
        Map.entry('\u00F7', '\u1EEF'), // ữ
        Map.entry('\u00F8', '\u1EE9'), // ứ
        Map.entry('\u00F9', '\u1EF1'), // ự
        Map.entry('\u00FA', '\u1EF3'), // ỳ
        Map.entry('\u00FB', '\u1EF7'), // ỷ
        Map.entry('\u00FC', '\u1EF9'), // ỹ
        Map.entry('\u00FD', '\u00FD'), // ý
        Map.entry('\u00FE', '\u1EF5')  // ỵ
    );

    private Tcvn3Converter() {}

    static boolean isStrongMarker(char ch) {
        return switch (ch) {
            case '\u00A1', '\u00A2', '\u00A3', '\u00A4', '\u00A5', '\u00A6', '\u00A7',
                 '\u00A8', '\u00A9', '\u00AA', '\u00AB', '\u00AC', '\u00AD', '\u00AE',
                 '\u00B5', '\u00B6', '\u00B7', '\u00B8', '\u00B9', '\u00BB', '\u00BC',
                 '\u00BD', '\u00BE', '\u00C6', '\u00C7', '\u00C8', '\u00C9', '\u00CB',
                 '\u00CC', '\u00CE', '\u00CF', '\u00D0', '\u00D1', '\u00D2', '\u00D3',
                 '\u00D5', '\u00D6', '\u00D7', '\u00D8', '\u00DC', '\u00DE', '\u00DF',
                 '\u00E4', '\u00E5', '\u00E6', '\u00E7', '\u00EB', '\u00EE', '\u00EF',
                 '\u00F1', '\u00F5', '\u00F6', '\u00F7', '\u00F8', '\u00FB', '\u00FC',
                 '\u00FE' -> true;
            default -> false;
        };
    }

    static boolean containsStrongMarker(String text) {
        if (text == null || text.isEmpty()) return false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (isStrongMarker(ch)) return true;
            if (i > 0 && (ch == '\u00D4' || ch == '\u00CA' || ch == '\u00DD') && Character.isLetter(text.charAt(i - 1))) {
                return true;
            }
        }
        return false;
    }

    static boolean containsHighUnicode(String text) {
        if (text == null || text.isEmpty()) return false;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > '\u00FF') return true;
        }
        return false;
    }

    static String toUnicode(String text, boolean sheetIsTcvn3) {
        if (text == null || text.isEmpty()) return text;
        boolean cellHasMarker = containsStrongMarker(text);
        boolean cellHasHighUnicode = containsHighUnicode(text);
        if (!cellHasMarker && (!sheetIsTcvn3 || cellHasHighUnicode)) {
            return Normalizer.normalize(text, Normalizer.Form.NFC);
        }
        StringBuilder out = new StringBuilder(text.length());
        Matcher m = TOKEN.matcher(text);
        while (m.find()) {
            String word = m.group(1);
            if (word == null) {
                out.append(m.group(2));
                continue;
            }
            if (containsHighUnicode(word) || MULTIPLY.matcher(word).matches()) {
                out.append(word);
                continue;
            }
            boolean convertToken;
            if (containsStrongMarker(word)) {
                convertToken = true;
            } else if (cellHasMarker && !cellHasHighUnicode) {
                convertToken = true;
            } else if (sheetIsTcvn3 && !cellHasHighUnicode) {
                convertToken = !UNICODE_AMBIGUOUS_WORDS.matcher(word).matches();
            } else if (cellHasMarker) {
                convertToken = TCVN3_WORD_PATTERNS.matcher(word).find();
            } else {
                convertToken = false;
            }
            if (!convertToken) {
                out.append(word);
                continue;
            }
            for (int i = 0; i < word.length(); i++) {
                char c = word.charAt(i);
                out.append(MAP.getOrDefault(c, c));
            }
        }
        return Normalizer.normalize(out.toString(), Normalizer.Form.NFC);
    }
}
