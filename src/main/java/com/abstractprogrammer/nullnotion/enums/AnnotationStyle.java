package com.abstractprogrammer.nullnotion.enums;

public enum AnnotationStyle {
    JETBRAINS("JetBrains", "org.jetbrains.annotations.Nullable", "org.jetbrains.annotations.NotNull"),
    JSPECIFY("JSpecify", "org.jspecify.annotations.Nullable", "org.jspecify.annotations.NonNull"),
    SPRING("Spring", "org.springframework.lang.Nullable", "org.springframework.lang.NonNull");

    private final String label;
    private final String nullable;
    private final String nonNull;

    AnnotationStyle(String label, String nullable, String nonNull) {
        this.label = label;
        this.nullable = nullable;
        this.nonNull = nonNull;
    }

    public String annotation(boolean allowsNull) {
        return allowsNull ? nullable : nonNull;
    }

    @Override
    public String toString() {
        return label;
    }
}
