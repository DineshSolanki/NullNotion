package com.abstractprogrammer.nullnotion.util;

import com.abstractprogrammer.nullnotion.enums.AnnotationStyle;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiField;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;

public class AnnotationHelperTest extends LightJavaCodeInsightFixtureTestCase {
    @Override
    protected LightProjectDescriptor getProjectDescriptor() {
        return JAVA_21;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.addClass("package jakarta.persistence; public @interface Entity { String name() default \"\"; }");
        myFixture.addClass("package jakarta.persistence; public @interface Table { String name() default \"\"; String schema() default \"\"; String catalog() default \"\"; }");
        myFixture.addClass("package jakarta.persistence; public @interface Column { String name() default \"\"; String table() default \"\"; }");
        myFixture.addClass("package org.springframework.lang; public @interface Nullable {}");
        myFixture.addClass("package org.springframework.lang; public @interface NonNull {}");
    }

    public void testUsesExactTableAndSchemaAndPreservesExistingAnnotations() throws Exception {
        PsiClass entity = myFixture.addClass("""
                import jakarta.persistence.*;
                @Entity @Table(name = Account.TABLE, schema = "app")
                class Account {
                    static final String TABLE = "customer_account";
                    @Column String label;
                    @Column String nickname;
                    @Column @org.springframework.lang.Nullable String existing;
                    @Column int count;
                    @Column(table = "details") String note;
                    String unmapped;
                }
                """);
        try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:annotations");
             Statement sql = connection.createStatement()) {
            sql.execute("CREATE SCHEMA app");
            sql.execute("CREATE TABLE app.customer_account (label VARCHAR NOT NULL, nickname VARCHAR, existing VARCHAR NOT NULL, count INT, note VARCHAR, unmapped VARCHAR)");
            sql.execute("CREATE TABLE app.customerXaccount (label VARCHAR)");
            sql.execute("CREATE TABLE public.customer_account (label VARCHAR)");
            EntityMapping.Table table = EntityMapping.table(entity);
            assertNotNull(table);
            assertEquals("customer_account", table.name());
            Map<String, Boolean> columnMetadata = ColumnMetadata.read(connection, table, new EmptyProgressIndicator());
            assertEquals(Boolean.FALSE, columnMetadata.get("LABEL"));
            assertEquals(Boolean.TRUE, columnMetadata.get("NICKNAME"));

            Map<String, Boolean> columns = Map.of("label", columnMetadata.get("LABEL"), "nickname", columnMetadata.get("NICKNAME"),
                    "existing", false, "count", true, "note", true, "unmapped", true);
            WriteCommandAction.runWriteCommandAction(getProject(), () -> {
                assertEquals(new AnnotationHelper.EditResult(2, 0), AnnotationHelper.applyAnnotations(entity, columns, AnnotationStyle.SPRING));
                assertEquals(new AnnotationHelper.EditResult(0, 0), AnnotationHelper.applyAnnotations(entity, columns, AnnotationStyle.SPRING));
            });
        }
        assertTrue(field(entity, "label").hasAnnotation("org.springframework.lang.NonNull"));
        assertTrue(field(entity, "nickname").hasAnnotation("org.springframework.lang.Nullable"));
        assertTrue(field(entity, "existing").hasAnnotation("org.springframework.lang.Nullable"));
        assertFalse(field(entity, "existing").hasAnnotation("org.springframework.lang.NonNull"));
        assertFalse(field(entity, "count").hasAnnotation("org.springframework.lang.Nullable"));
        assertFalse(field(entity, "note").hasAnnotation("org.springframework.lang.Nullable"));
        assertFalse(field(entity, "unmapped").hasAnnotation("org.springframework.lang.Nullable"));
    }

    public void testDefaultsAndMissingAnnotationLibrary() {
        PsiClass entity = myFixture.addClass("""
                import jakarta.persistence.*;
                @Entity(name = "accounts")
                class Account { @Column String label; }
                """);
        assertEquals("accounts", EntityMapping.table(entity).name());
        assertEquals("label", EntityMapping.column(field(entity, "label"), entity));
        WriteCommandAction.runWriteCommandAction(getProject(), () ->
                assertEquals(new AnnotationHelper.EditResult(0, 1),
                        AnnotationHelper.applyAnnotations(entity, Map.of("label", true), AnnotationStyle.JSPECIFY)));
        assertFalse(field(entity, "label").hasAnnotation("org.jspecify.annotations.Nullable"));
    }

    private static PsiField field(PsiClass psiClass, String name) {
        PsiField field = psiClass.findFieldByName(name, false);
        assertNotNull(field);
        return field;
    }
}
