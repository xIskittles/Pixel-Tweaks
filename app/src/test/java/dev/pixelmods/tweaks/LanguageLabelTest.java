package dev.pixelmods.tweaks;

import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.*;

public class LanguageLabelTest {
    @Test public void keepsBothDirections() {
        assertEquals("Англ.", LanguageLabel.compact("Английский ", "Русский"));
        assertEquals("Рус.", LanguageLabel.compact(" Русский", "Английский"));
        assertEquals("Авто", LanguageLabel.compact("Определить язык", "Русский"));
    }

    @Test public void russianLanguagePairs() {
        java.util.Set<String> names = new java.util.HashSet<>();
        for (String code : Locale.getISOLanguages())
            names.add(new Locale(code).getDisplayLanguage(new Locale("ru")));
        names.add("китайский (традиционный)");
        names.add("китайский (упрощенный)");
        names.add("португальский (Бразилия)");
        names.add("португальский (Португалия)");
        for (String a : names) for (String b : names) {
            String label = LanguageLabel.compact(a, b);
            assertFalse(label.isEmpty());
            assertTrue(label, label.length() <= 5);
            if (!a.equals(b)) assertNotEquals(a + " / " + b, label, LanguageLabel.compact(b, a));
        }
    }
}
