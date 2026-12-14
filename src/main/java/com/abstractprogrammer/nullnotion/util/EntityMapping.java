package com.abstractprogrammer.nullnotion.util;

import com.abstractprogrammer.nullnotion.enums.NamingStrategy;
import com.intellij.codeInsight.AnnotationUtil;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiField;
import org.jetbrains.annotations.Nullable;

final class EntityMapping {
    record Table(String catalog, String schema, String name) {}
    record Column(String name, String reason) {
        static Column mapped(String name) {
            return new Column(name, null);
        }

        static Column skipped(String reason) {
            return new Column(null, reason);
        }
    }

    private EntityMapping() {}

    static boolean isEntity(PsiClass candidate) {
        return candidate.getName() != null
                && (candidate.hasAnnotation("jakarta.persistence.Entity") || candidate.hasAnnotation("javax.persistence.Entity"));
    }

    static @Nullable Table table(PsiClass entity, NamingStrategy naming) {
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
            if (name != null) {
                name = naming.implicitName(name.isEmpty() ? entity.getName() : name);
            }
        }
        return name == null ? null : new Table(catalog, schema, name);
    }

    static Column column(PsiField field, PsiClass entity, NamingStrategy naming) {
        String namespace = namespace(entity);
        if (field.hasAnnotation(namespace + "Transient")) {
            return Column.skipped("JPA transient field");
        }
        if (field.hasAnnotation(namespace + "GeneratedValue")) {
            return Column.skipped("Generated ID may be null before persistence");
        }
        PsiAnnotation column = field.getAnnotation(namespace + "Column");
        PsiAnnotation join = field.getAnnotation(namespace + "JoinColumn");
        if (join != null && !"".equals(value(join, "table"))) {
            return Column.skipped("Join column uses an explicit table");
        }
        if (join != null && (field.hasAnnotation(namespace + "OneToMany") || field.hasAnnotation(namespace + "ManyToMany")
                || field.hasAnnotation(namespace + "ElementCollection"))) {
            return Column.skipped("Collection join uses a different table");
        }
        if (field.hasAnnotation(namespace + "JoinTable") || field.hasAnnotation(namespace + "JoinColumns")) {
            return Column.skipped("Join table or composite join");
        }
        if (column != null) {
            if (!"".equals(value(column, "table"))) {
                return Column.skipped("Column uses an explicit table");
            }
            String name = value(column, "name");
            if (name == null) {
                return Column.skipped("Column name could not be resolved");
            }
            return Column.mapped(name.isEmpty() ? naming.implicitName(field.getName()) : name);
        }
        String joinName = value(join, "name");
        return joinName == null || joinName.isEmpty()
                ? Column.skipped("No supported field mapping")
                : Column.mapped(joinName);
    }

    private static String namespace(PsiClass entity) {
        return entity.hasAnnotation("jakarta.persistence.Entity") ? "jakarta.persistence." : "javax.persistence.";
    }

    private static @Nullable String value(PsiAnnotation annotation, String attribute) {
        PsiAnnotationMemberValue member = annotation == null ? null : annotation.findDeclaredAttributeValue(attribute);
        return member == null ? "" : AnnotationUtil.getStringAttributeValue(member);
    }
}
