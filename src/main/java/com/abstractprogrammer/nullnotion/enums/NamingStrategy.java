package com.abstractprogrammer.nullnotion.enums;

import java.util.Locale;
import java.util.regex.Pattern;

public enum NamingStrategy {
    EXACT("Use Java names"),
    SNAKE_CASE("Convert Java names to snake_case");

    private static final Pattern ACRONYM_BOUNDARY = Pattern.compile("([A-Z])([A-Z][a-z])");
    private static final Pattern WORD_BOUNDARY = Pattern.compile("([a-z0-9])([A-Z])");

    private final String label;

    NamingStrategy(String label) {
        this.label = label;
    }

    public String implicitName(String name) {
        if (this == EXACT) {
            return name;
        }
        String words = ACRONYM_BOUNDARY.matcher(name).replaceAll("$1_$2");
        return WORD_BOUNDARY.matcher(words).replaceAll("$1_$2").toLowerCase(Locale.ROOT);
    }

    @Override
    public String toString() {
        return label;
    }
}
