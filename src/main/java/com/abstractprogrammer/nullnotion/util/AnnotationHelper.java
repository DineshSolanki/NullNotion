package com.abstractprogrammer.nullnotion.util;

import com.abstractprogrammer.nullnotion.component.PreviewDialog;
import com.abstractprogrammer.nullnotion.configurable.SettingsConfigurable;
import com.abstractprogrammer.nullnotion.enums.AnnotationStyle;
import com.abstractprogrammer.nullnotion.enums.NamingStrategy;
import com.abstractprogrammer.nullnotion.model.AnnotationPreview;
import com.abstractprogrammer.nullnotion.model.AnnotationPreview.FileChange;
import com.abstractprogrammer.nullnotion.model.BasicAddress;
import com.abstractprogrammer.nullnotion.service.ConnectionSettings;
import com.abstractprogrammer.nullnotion.service.ConnectionSettings.Configuration;
import com.intellij.codeInsight.NullableNotNullManager;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiModifierList;
import com.intellij.psi.PsiPrimitiveType;
import com.intellij.psi.codeStyle.JavaCodeStyleManager;
import org.jetbrains.annotations.NotNull;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

public final class AnnotationHelper {
    record FieldMapping(String name, String column, String reason) {}
    record Entity(int classIndex, String name, EntityMapping.Table table, List<FieldMapping> fields) {}
    record Snapshot(VirtualFile file, String label, String source, List<Entity> entities) {}
    record Edit(int classIndex, String field, String annotation) {}
    record FilePlan(Snapshot snapshot, List<Edit> edits, List<String> details) {}

    private static final String STALE = "The source or NullNotion settings changed. Close this preview and run it again.";

    private AnnotationHelper() {}

    public static boolean isEntity(PsiClass candidate) {
        return EntityMapping.isEntity(candidate);
    }

    public static void processAnnotations(Project project, List<VirtualFile> files) {
        ConnectionSettings settings = ConnectionSettings.getInstance(project);
        long revision = settings.revision();
        Configuration configuration = settings.configuration();
        String error = configuration.connection().validationError();
        if (error != null) {
            notifyUser(project, configuration.connection().url().isBlank()
                    ? "Set up a database connection to preview nullability changes." : error, NotificationType.WARNING, true);
            return;
        }

        PsiDocumentManager.getInstance(project).commitAllDocuments();
        ProgressManager.getInstance().run(new Task.Backgroundable(project, "Scanning Database Nullability", true) {
            private final List<FileChange> changes = new ArrayList<>();
            private String database;
            private String failure;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                indicator.setIndeterminate(true);
                indicator.setText("Connecting to the database");
                try (Connection connection = configuration.connection().open(settings.password(configuration.connection()))) {
                    indicator.checkCanceled();
                    database = describeDatabase(configuration, connection);
                    Map<EntityMapping.Table, ColumnMetadata.TableColumns> tables = new HashMap<>();
                    indicator.setIndeterminate(false);
                    for (int index = 0; index < files.size(); index++) {
                        indicator.checkCanceled();
                        VirtualFile file = files.get(index);
                        indicator.setText("Checking " + file.getName());
                        Snapshot snapshot = ReadAction.nonBlocking(() -> snapshot(project, file, configuration.namingStrategy()))
                                .inSmartMode(project).expireWith(project).executeSynchronously();
                        if (snapshot == null) {
                            changes.add(skippedFile(file, "File is unavailable"));
                        } else {
                            FilePlan plan = plan(snapshot, connection, configuration.annotationStyle(), tables, indicator);
                            changes.add(ReadAction.nonBlocking(() -> render(project, plan))
                                    .inSmartMode(project).expireWith(project).executeSynchronously());
                        }
                        indicator.setFraction((index + 1.0) / files.size());
                    }
                } catch (SQLException | IllegalArgumentException | IllegalStateException ex) {
                    failure = DatabaseHelper.describeFailure(ex);
                }
            }

            @Override
            public void onSuccess() {
                if (project.isDisposed()) {
                    return;
                }
                if (failure != null) {
                    notifyUser(project, failure, NotificationType.ERROR, true);
                    return;
                }
                if (settings.revision() != revision) {
                    notifyUser(project, STALE, NotificationType.WARNING, false);
                    return;
                }
                AnnotationPreview preview = new AnnotationPreview(database, List.copyOf(changes));
                new PreviewDialog(project, preview, selected -> {
                    String applyError = apply(project, selected, () -> settings.revision() == revision);
                    if (applyError == null) {
                        int count = selected.stream().mapToInt(FileChange::added).sum();
                        notifyUser(project, "Added %d nullability annotations in %d files. Use Undo to revert the batch."
                                .formatted(count, selected.size()), NotificationType.INFORMATION, false);
                    }
                    return applyError;
                }).show();
            }
        });
    }

    private static String describeDatabase(Configuration configuration, Connection connection) throws SQLException {
        StringBuilder description = new StringBuilder(configuration.connection().type().toString());
        BasicAddress address = BasicAddress.parse(configuration.connection().type(), configuration.connection().url());
        if (address != null) {
            description.append("  ·  ").append(address.displayName());
        } else {
            description.append("  ·  Custom JDBC connection");
        }
        String catalog = connection.getCatalog();
        String schema = DatabaseHelper.currentSchema(connection);
        if (catalog != null && !catalog.isBlank()) {
            description.append("  ·  Catalog ").append(catalog);
        }
        if (schema != null && !schema.isBlank()) {
            description.append("  ·  Schema ").append(schema);
        }
        return description.toString();
    }

    static Snapshot snapshot(Project project, VirtualFile file, NamingStrategy naming) {
        if (!(PsiManager.getInstance(project).findFile(file) instanceof PsiJavaFile javaFile)) {
            return null;
        }
        Set<String> known = existingAnnotations(project);
        List<Entity> entities = new ArrayList<>();
        PsiClass[] classes = javaFile.getClasses();
        for (int index = 0; index < classes.length; index++) {
            PsiClass entity = classes[index];
            if (!isEntity(entity)) {
                continue;
            }
            List<FieldMapping> fields = new ArrayList<>();
            for (PsiField field : entity.getFields()) {
                if (field.hasModifierProperty(PsiModifier.STATIC)) {
                    continue;
                }
                EntityMapping.Column mapping = EntityMapping.column(field, entity, naming);
                String reason = mapping.reason();
                PsiModifierList modifiers = field.getModifierList();
                if (reason == null && (field.getType() instanceof PsiPrimitiveType
                        || field.hasModifierProperty(PsiModifier.TRANSIENT) || modifiers == null)) {
                    reason = "Field does not accept a reference nullability annotation";
                }
                if (reason == null && (hasNullability(modifiers.getAnnotations(), known)
                        || hasNullability(field.getType().getAnnotations(), known))) {
                    reason = "Already annotated";
                }
                fields.add(new FieldMapping(field.getName(), mapping.name(), reason));
            }
            entities.add(new Entity(index, entity.getName(), EntityMapping.table(entity, naming), fields));
        }
        return new Snapshot(file, file.getPresentableUrl(), javaFile.getText(), entities);
    }

    static FilePlan plan(Snapshot snapshot, Connection connection, AnnotationStyle style,
                         Map<EntityMapping.Table, ColumnMetadata.TableColumns> tables, ProgressIndicator indicator) throws SQLException {
        List<String> details = new ArrayList<>();
        List<Edit> edits = new ArrayList<>();
        if (snapshot.entities().isEmpty()) {
            details.add("No Java JPA entity found");
        }
        DatabaseMetaData metadata = connection.getMetaData();
        for (Entity entity : snapshot.entities()) {
            indicator.checkCanceled();
            ColumnMetadata.TableColumns table = findTable(entity, connection, tables, indicator, details);
            for (FieldMapping field : entity.fields()) {
                indicator.checkCanceled();
                String label = entity.name() + "." + field.name();
                if (field.reason() != null) {
                    details.add(label + "  ·  " + field.reason());
                } else if (table != null) {
                    String column = ColumnMetadata.identifier(metadata, field.column());
                    if (!table.columns().containsKey(column)) {
                        details.add(label + "  ·  Column " + field.column() + " was not found");
                    } else if (table.columns().get(column) == null) {
                        details.add(label + "  ·  Database did not report nullability for " + field.column());
                    } else {
                        edits.add(new Edit(entity.classIndex(), field.name(), style.annotation(table.columns().get(column))));
                    }
                }
            }
        }
        return new FilePlan(snapshot, edits, details);
    }

    private static ColumnMetadata.TableColumns findTable(Entity entity, Connection connection,
            Map<EntityMapping.Table, ColumnMetadata.TableColumns> tables, ProgressIndicator indicator, List<String> details) {
        EntityMapping.Table mapping = entity.table();
        if (mapping == null) {
            details.add(entity.name() + "  ·  Table mapping could not be resolved");
            return null;
        }
        try {
            ColumnMetadata.TableColumns table = tables.get(mapping);
            if (table == null) {
                table = ColumnMetadata.inspect(connection, mapping, indicator);
                tables.put(mapping, table);
            }
            if (table.identity() != null) {
                details.add(entity.name() + "  ·  Table " + table.identity().displayName());
                return table;
            }
            String qualified = new ColumnMetadata.TableIdentity(mapping.catalog(), mapping.schema(), mapping.name()).displayName();
            details.add(entity.name() + "  ·  Table " + qualified + " was not found. Check the schema and table name.");
        } catch (ColumnMetadata.AmbiguousTableException ex) {
            details.add(entity.name() + "  ·  Table " + mapping.name() + " is ambiguous. Specify the schema in @Table.");
        } catch (SQLException ex) {
            details.add(entity.name() + "  ·  Could not read column metadata. " + DatabaseHelper.describeFailure(ex));
        }
        return null;
    }

    static FileChange render(Project project, FilePlan plan) {
        Snapshot snapshot = plan.snapshot();
        if (!(PsiManager.getInstance(project).findFile(snapshot.file()) instanceof PsiJavaFile source)
                || !snapshot.source().equals(source.getText())) {
            return skippedFile(snapshot.file(), "File changed while scanning. Run the preview again.");
        }
        if (plan.edits().isEmpty()) {
            return new FileChange(snapshot.file(), snapshot.label(), snapshot.source(), snapshot.source(), 0, plan.details());
        }
        if (!source.isWritable()) {
            return skippedFile(snapshot.file(), "File is read-only");
        }

        List<String> details = new ArrayList<>(plan.details());
        PsiJavaFile copy = (PsiJavaFile) source.copy();
        PsiClass[] originalClasses = source.getClasses();
        PsiClass[] copyClasses = copy.getClasses();
        JavaPsiFacade facade = JavaPsiFacade.getInstance(project);
        JavaCodeStyleManager codeStyle = JavaCodeStyleManager.getInstance(project);
        int count = 0;
        for (Edit edit : plan.edits()) {
            PsiClass entity = originalClasses[edit.classIndex()];
            PsiField original = entity.findFieldByName(edit.field(), false);
            PsiField target = copyClasses[edit.classIndex()].findFieldByName(edit.field(), false);
            if (original == null || target == null || target.getModifierList() == null) {
                continue;
            }
            String label = entity.getName() + "." + edit.field();
            if (facade.findClass(edit.annotation(), original.getResolveScope()) == null) {
                details.add(label + "  ·  Missing " + edit.annotation() + " in this module");
                continue;
            }
            codeStyle.shortenClassReferences(target.getModifierList().addAnnotation(edit.annotation()));
            count++;
        }
        return new FileChange(snapshot.file(), snapshot.label(), snapshot.source(), copy.getText(), count, List.copyOf(details));
    }

    static String apply(Project project, List<FileChange> selected, BooleanSupplier settingsCurrent) {
        if (project.isDisposed() || DumbService.isDumb(project) || !settingsCurrent.getAsBoolean()) {
            return STALE;
        }
        Map<FileChange, Document> documents = new LinkedHashMap<>();
        for (FileChange file : selected) {
            if (!file.file().isValid() || !file.file().isWritable()) {
                return "A selected file is unavailable or read-only. Close this preview and run it again.";
            }
            Document document = FileDocumentManager.getInstance().getDocument(file.file());
            if (document == null || !document.isWritable() || !file.before().contentEquals(document.getCharsSequence())) {
                return STALE;
            }
            documents.put(file, document);
        }
        // Run from the preview dialog on the EDT, where no other write command can interleave.
        WriteCommandAction.writeCommandAction(project).withName("Apply Database Nullability").withGlobalUndo()
                .run(() -> documents.forEach((file, document) -> replaceChangedText(document, file.before(), file.after())));
        return null;
    }

    private static void replaceChangedText(Document document, String before, String after) {
        int start = 0;
        int beforeEnd = before.length();
        int afterEnd = after.length();
        while (start < beforeEnd && start < afterEnd && before.charAt(start) == after.charAt(start)) {
            start++;
        }
        while (beforeEnd > start && afterEnd > start && before.charAt(beforeEnd - 1) == after.charAt(afterEnd - 1)) {
            beforeEnd--;
            afterEnd--;
        }
        document.replaceString(start, beforeEnd, after.substring(start, afterEnd));
    }

    private static FileChange skippedFile(VirtualFile file, String reason) {
        return new FileChange(file, file.getPresentableUrl(), "", "", 0, List.of(reason));
    }

    private static Set<String> existingAnnotations(Project project) {
        NullableNotNullManager nullability = NullableNotNullManager.getInstance(project);
        Set<String> existing = new HashSet<>(nullability.getNullables());
        existing.addAll(nullability.getNotNulls());
        for (AnnotationStyle known : AnnotationStyle.values()) {
            existing.add(known.annotation(true));
            existing.add(known.annotation(false));
        }
        return existing;
    }

    private static boolean hasNullability(PsiAnnotation[] annotations, Set<String> existing) {
        for (PsiAnnotation annotation : annotations) {
            if (existing.contains(annotation.getQualifiedName())) {
                return true;
            }
        }
        return false;
    }

    private static void notifyUser(Project project, String message, NotificationType type, boolean openSettings) {
        if (project.isDisposed()) {
            return;
        }
        Notification notification = NotificationGroupManager.getInstance().getNotificationGroup("NullNotion")
                .createNotification("NullNotion", message, type);
        if (openSettings) {
            notification.addAction(NotificationAction.createSimple("Open Settings",
                    () -> ShowSettingsUtil.getInstance().showSettingsDialog(project, SettingsConfigurable.class)));
        }
        notification.notify(project);
    }
}
