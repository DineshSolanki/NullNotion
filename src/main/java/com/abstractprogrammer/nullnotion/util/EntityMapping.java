package com.abstractprogrammer.nullnotion.util;

import com.intellij.codeInsight.AnnotationUtil;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiField;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

final class EntityMapping {
    record Table(String catalog, String schema, String name) {}

    private EntityMapping() {}

    static boolean isEntity(PsiClass candidate) {
        return candidate.getName() != null
                && (candidate.hasAnnotation("jakarta.persistence.Entity") || candidate.hasAnnotation("javax.persistence.Entity"));
    }

    static @Nullable Table table(PsiClass entity) {
        String namespace = namespace(entity);
        PsiAnnotation table = entity.getAnnotation(namespace + "Table");
        String name = value(table, "name");
        String catalog = value(table, "catalog");
        String schema = value(table, "schema");
        if (name == null || catalog == null || schema == null) {
            return null;
        }
        if (name.isEmpty()) {
            name = value(entity.getAnnotation(namespace + "Entity"), "name");
        }
        return name == null ? null : new Table(catalog, schema, name.isEmpty() ? entity.getName() : name);
    }

    static String column(PsiField field, PsiClass entity) {
        String namespace = namespace(entity);
        if (field.hasAnnotation(namespace + "Transient")) {
            return "";
        }
        PsiAnnotation column = field.getAnnotation(namespace + "Column");
        if (column != null) {
            if (!"".equals(value(column, "table"))) {
                return "";
            }
            String name = value(column, "name");
            return "".equals(name) ? field.getName() : Objects.requireNonNullElse(name, "");
        }
        return Objects.requireNonNullElse(value(field.getAnnotation(namespace + "JoinColumn"), "name"), "");
    }

    private static String namespace(PsiClass entity) {
        return entity.hasAnnotation("jakarta.persistence.Entity") ? "jakarta.persistence." : "javax.persistence.";
    }

    private static @Nullable String value(PsiAnnotation annotation, String attribute) {
        PsiAnnotationMemberValue member = annotation == null ? null : annotation.findDeclaredAttributeValue(attribute);
        return member == null ? "" : AnnotationUtil.getStringAttributeValue(member);
    }
}
