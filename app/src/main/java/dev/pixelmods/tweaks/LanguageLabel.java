package dev.pixelmods.tweaks;

import java.util.Locale;
import java.text.BreakIterator;

final class LanguageLabel {
    static String compact(String raw, String other) {
        String label = compact(raw);
        if (raw.equals(other) || !label.equals(compact(other))) return label;
        // Abbreviations can collide, e.g. турецкий and туркменский.
        BreakIterator chars = BreakIterator.getCharacterInstance(Locale.ROOT);
        chars.setText(raw);
        int start = 0;
        for (int end = chars.next(); end != BreakIterator.DONE; end = chars.next()) {
            if (!other.startsWith(raw.substring(0, end))) {
                int first = raw.offsetByCodePoints(0, 1);
                return raw.substring(0, first) + "·" + raw.substring(start, end);
            }
            start = end;
        }
        return label;
    }

    private static String compact(String raw) {
        String name = raw.trim();
        String key = name.toLowerCase(Locale.ROOT);
        if (key.contains("упрощ") || key.contains("simplified")) return "简体";
        if (key.contains("традиц") || key.contains("traditional")) return "繁體";
        return switch (key) {
            case "английский" -> "Англ.";
            case "русский" -> "Рус.";
            case "немецкий" -> "Нем.";
            case "французский" -> "Фр.";
            case "испанский" -> "Исп.";
            case "определить язык", "detect language", "автоопределение" -> "Авто";
            default -> shorten(name);
        };
    }

    private static String shorten(String name) {
        BreakIterator chars = BreakIterator.getCharacterInstance(Locale.ROOT);
        chars.setText(name);
        int end = chars.next(4);
        if (end == BreakIterator.DONE || end == name.length()) return name;
        int variant = name.indexOf('(');
        if (variant > 0 && variant + 1 < name.length() - 1) {
            chars.first();
            return name.substring(0, chars.next(2)) + "·"
                    + name.substring(variant + 1, chars.following(variant + 1));
        }
        chars.first();
        return name.substring(0, chars.next(3)).trim() + ".";
    }
}
