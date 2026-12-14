package com.abstractprogrammer.nullnotion.util;

import com.abstractprogrammer.nullnotion.enums.AnnotationStyle;
import com.abstractprogrammer.nullnotion.enums.NamingStrategy;
import com.abstractprogrammer.nullnotion.model.AnnotationPreview.FileChange;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.command.undo.UndoManager;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.psi.PsiClass;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;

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
        myFixture.addClass("package jakarta.persistence; public @interface JoinColumn { String name() default \"\"; String table() default \"\"; }");
        myFixture.addClass("package jakarta.persistence; public @interface GeneratedValue {}");
        myFixture.addClass("package org.springframework.lang; public @interface Nullable {}");
        myFixture.addClass("package org.springframework.lang; public @interface NonNull {}");
    }

    public void testExactSchemaAndSkippedReasonsInPreview() throws Exception {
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
                    @JoinColumn(name = "owner", table = "details") String owner;
                    @GeneratedValue @Column String id;
                    @Column String absent;
                    String unmapped;
                }
                """);
        try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:exact");
             Statement sql = connection.createStatement()) {
            sql.execute("CREATE SCHEMA app");
            sql.execute("CREATE TABLE app.customer_account (label VARCHAR NOT NULL, nickname VARCHAR, existing VARCHAR NOT NULL, count INT, note VARCHAR, owner VARCHAR NOT NULL, id VARCHAR NOT NULL, unmapped VARCHAR)");
            sql.execute("CREATE TABLE app.customerXaccount (label VARCHAR)");
            sql.execute("CREATE TABLE public.customer_account (label VARCHAR)");
            FileChange preview = preview(entity, connection, NamingStrategy.EXACT, AnnotationStyle.SPRING);
            assertEquals(2, preview.added());
            assertTrue(preview.after().contains("import org.springframework.lang.NonNull;"));
            assertTrue(preview.after().contains("@NonNull"));
            assertTrue(preview.details().stream().anyMatch(line -> line.contains("Account.owner") && line.contains("explicit table")));
            assertTrue(preview.details().stream().anyMatch(line -> line.contains("Account.id") && line.contains("Generated ID")));
            assertTrue(preview.details().stream().anyMatch(line -> line.contains("Account.existing") && line.contains("Already annotated")));
            assertTrue(preview.details().stream().anyMatch(line -> line.contains("Account.absent") && line.contains("was not found")));
            assertEquals(preview.before(), entity.getContainingFile().getText());
        }
    }

    public void testNamingStrategyAndMissingAnnotationLibrary() throws Exception {
        PsiClass entity = myFixture.addClass("""
                import jakarta.persistence.*;
                @Entity
                class CustomerAccount { @Column String displayName; }
                """);
        try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:naming");
             Statement sql = connection.createStatement()) {
            sql.execute("CREATE TABLE customer_account (display_name VARCHAR)");
            FileChange exact = preview(entity, connection, NamingStrategy.EXACT, AnnotationStyle.SPRING);
            assertFalse(exact.hasChanges());
            assertTrue(exact.details().stream().anyMatch(line -> line.contains("Table CustomerAccount was not found")));
            FileChange snake = preview(entity, connection, NamingStrategy.SNAKE_CASE, AnnotationStyle.SPRING);
            assertEquals(1, snake.added());
            FileChange missing = preview(entity, connection, NamingStrategy.SNAKE_CASE, AnnotationStyle.JSPECIFY);
            assertFalse(missing.hasChanges());
            assertTrue(missing.details().stream().anyMatch(line -> line.contains("Missing org.jspecify.annotations.Nullable")));
        }
    }

    public void testStalePreviewChangesNothing() throws Exception {
        PsiClass first = myFixture.addClass("import jakarta.persistence.*; @Entity class FirstEntity { @Column String name; }");
        PsiClass second = myFixture.addClass("import jakarta.persistence.*; @Entity class SecondEntity { @Column String name; }");
        try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:stale");
             Statement sql = connection.createStatement()) {
            sql.execute("CREATE TABLE FirstEntity (name VARCHAR)");
            sql.execute("CREATE TABLE SecondEntity (name VARCHAR)");
            FileChange one = preview(first, connection, NamingStrategy.EXACT, AnnotationStyle.SPRING);
            FileChange two = preview(second, connection, NamingStrategy.EXACT, AnnotationStyle.SPRING);
            assertNotNull(AnnotationHelper.apply(getProject(), List.of(one, two), () -> false));
            WriteCommandAction.runWriteCommandAction(getProject(), () -> document(two).insertString(0, "// changed\\n"));
            assertNotNull(AnnotationHelper.apply(getProject(), List.of(one, two), () -> true));
            assertEquals(one.before(), document(one).getText());
            assertTrue(document(two).getText().startsWith("// changed"));
        }
    }

    public void testAppliesSelectedFilesAndUndoesBatchTogether() throws Exception {
        PsiClass first = myFixture.addClass("import jakarta.persistence.*; @Entity class FirstEntity { @Column String name; }");
        PsiClass second = myFixture.addClass("import jakarta.persistence.*; @Entity class SecondEntity { @Column String name; }");
        PsiClass third = myFixture.addClass("import jakarta.persistence.*; @Entity class ThirdEntity { @Column String name; }");
        try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:batch");
             Statement sql = connection.createStatement()) {
            sql.execute("CREATE TABLE FirstEntity (name VARCHAR)");
            sql.execute("CREATE TABLE SecondEntity (name VARCHAR)");
            sql.execute("CREATE TABLE ThirdEntity (name VARCHAR)");
            FileChange one = preview(first, connection, NamingStrategy.EXACT, AnnotationStyle.SPRING);
            FileChange two = preview(second, connection, NamingStrategy.EXACT, AnnotationStyle.SPRING);
            FileChange three = preview(third, connection, NamingStrategy.EXACT, AnnotationStyle.SPRING);
            assertNull(AnnotationHelper.apply(getProject(), List.of(one, two), () -> true));
            assertEquals(one.after(), document(one).getText());
            assertEquals(two.after(), document(two).getText());
            assertEquals(three.before(), document(three).getText());
            com.intellij.psi.PsiDocumentManager.getInstance(getProject()).commitAllDocuments();
            UndoManager undo = UndoManager.getInstance(getProject());
            assertTrue(undo.isUndoAvailable(null));
            undo.undo(null);
            assertEquals(one.before(), document(one).getText());
            assertEquals(two.before(), document(two).getText());
        }
    }

    private FileChange preview(PsiClass entity, Connection connection, NamingStrategy naming, AnnotationStyle library) throws Exception {
        var file = entity.getContainingFile().getVirtualFile();
        return ApplicationManager.getApplication().executeOnPooledThread(() -> {
            var snapshot = ReadAction.nonBlocking(() -> AnnotationHelper.snapshot(getProject(), file, naming)).executeSynchronously();
            var plan = AnnotationHelper.plan(snapshot, connection, library, new HashMap<>(), new EmptyProgressIndicator());
            return ReadAction.nonBlocking(() -> AnnotationHelper.render(getProject(), plan)).executeSynchronously();
        }).get(15, java.util.concurrent.TimeUnit.SECONDS);
    }

    private static com.intellij.openapi.editor.Document document(FileChange file) {
        var document = FileDocumentManager.getInstance().getDocument(file.file());
        assertNotNull(document);
        return document;
    }
}
