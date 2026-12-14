package com.abstractprogrammer.nullnotion.util;

import com.abstractprogrammer.nullnotion.configurable.SettingsConfigurable;
import com.abstractprogrammer.nullnotion.enums.AnnotationStyle;
import com.abstractprogrammer.nullnotion.service.ConnectionSettings;
import com.abstractprogrammer.nullnotion.service.ConnectionSettings.Configuration;
import com.intellij.codeInsight.NullableNotNullManager;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiModifierList;
import com.intellij.psi.PsiPrimitiveType;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.codeStyle.JavaCodeStyleManager;
import org.jetbrains.annotations.NotNull;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class AnnotationHelper {
    record EditResult(int added, int missingDependencies) {}
    private record MappedEntity(EntityMapping.Table table, List<String> columns) {}

    private AnnotationHelper() {}

    public static boolean isEntity(PsiClass candidate) {
        return EntityMapping.isEntity(candidate);
    }

    public static void processAnnotations(Project project, List<SmartPsiElementPointer<PsiClass>> entities) {
        ConnectionSettings settings = ConnectionSettings.getInstance(project);
        Configuration configuration = settings.configuration();
        String error = configuration.connection().validationError();
        if (error != null) {
            notifyUser(project, configuration.connection().url().isBlank()
                    ? "Set up a database connection to start applying annotations." : error, NotificationType.WARNING, true);
            return;
        }

        ProgressManager.getInstance().run(new Task.Backgroundable(project, "Applying Database Nullability", true) {
            private int updated;
            private int checked;
            private int added;
            private int missingDependencies;
            private int unavailable;
            private String failure;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                indicator.setIndeterminate(true);
                indicator.setText("Connecting to the database");
                try (Connection connection = configuration.connection().open(settings.password(configuration.connection()))) {
                    indicator.checkCanceled();
                    indicator.setIndeterminate(false);
                    for (int index = 0; index < entities.size(); index++) {
                        indicator.checkCanceled();
                        indicator.setText("Checking Java file %d of %d".formatted(index + 1, entities.size()));
                        processFile(entities.get(index), connection, indicator);
                        indicator.setFraction((index + 1.0) / entities.size());
                    }
                } catch (SQLException | IllegalArgumentException | IllegalStateException ex) {
                    failure = DatabaseHelper.describeFailure(ex);
                }
            }

            private void processFile(SmartPsiElementPointer<PsiClass> entity, Connection connection, ProgressIndicator indicator) {
                MappedEntity mapping = ReadAction.nonBlocking(() -> readMapping(project, entity))
                        .expireWith(project)
                        .executeSynchronously();
                if (mapping == null) {
                    unavailable++;
                    return;
                }
                if (mapping.columns().isEmpty()) {
                    checked++;
                    return;
                }

                Map<String, Boolean> columns;
                Map<String, Boolean> byDeclaredName = new HashMap<>();
                try {
                    columns = ColumnMetadata.read(connection, mapping.table(), indicator);
                    DatabaseMetaData metadata = connection.getMetaData();
                    for (String column : mapping.columns()) {
                        String name = ColumnMetadata.identifier(metadata, column);
                        if (columns.containsKey(name)) {
                            byDeclaredName.put(column, columns.get(name));
                        }
                    }
                } catch (SQLException ex) {
                    unavailable++;
                    return;
                }
                if (byDeclaredName.isEmpty()) {
                    unavailable++;
                    return;
                }

                indicator.checkCanceled();
                ApplicationManager.getApplication().invokeAndWait(() -> {
                    if (project.isDisposed() || indicator.isCanceled() || DumbService.isDumb(project)) {
                        unavailable++;
                        return;
                    }
                    WriteCommandAction.writeCommandAction(project).withName("Apply Database Nullability").run(() -> {
                        PsiClass current = entity.getElement();
                        if (current == null || !current.getContainingFile().isWritable() || !isEntity(current)
                                || !mapping.table().equals(EntityMapping.table(current))) {
                            unavailable++;
                            return;
                        }
                        EditResult result = applyAnnotations(current, byDeclaredName, configuration.annotationStyle());
                        checked++;
                        missingDependencies += result.missingDependencies();
                        if (result.added() > 0) {
                            added += result.added();
                            updated++;
                        }
                    });
                }, indicator.getModalityState());
            }

            private String summary() {
                String summary = "Checked %d of %d Java files. Added %d annotations in %d files."
                        .formatted(checked, entities.size(), added, updated);
                if (unavailable > 0) {
                    summary += " Skipped %d files with unavailable column metadata or files that could no longer be edited."
                            .formatted(unavailable);
                }
                if (missingDependencies > 0) {
                    summary += " Add the selected annotation library to the project, or choose an installed library in Settings.";
                }
                return summary;
            }

            @Override
            public void onSuccess() {
                if (failure != null) {
                    notifyUser(project, failure + " " + summary(), NotificationType.ERROR, true);
                } else {
                    notifyUser(project, summary(), unavailable > 0 || missingDependencies > 0
                            ? NotificationType.WARNING : NotificationType.INFORMATION, missingDependencies > 0);
                }
            }

            @Override
            public void onCancel() {
                notifyUser(project, "Processing canceled. " + summary(), NotificationType.INFORMATION, false);
            }
        });
    }

    private static MappedEntity readMapping(Project project, SmartPsiElementPointer<PsiClass> entity) {
        PsiClass selected = entity.getElement();
        if (selected == null || DumbService.isDumb(project) || !isEntity(selected)) {
            return null;
        }
        EntityMapping.Table table = EntityMapping.table(selected);
        if (table == null) {
            return null;
        }
        List<String> columns = new ArrayList<>();
        for (PsiField field : selected.getFields()) {
            String column = EntityMapping.column(field, selected);
            if (!column.isEmpty() && isReferenceField(field)) {
                columns.add(column);
            }
        }
        return new MappedEntity(table, columns);
    }

    static EditResult applyAnnotations(PsiClass selected, Map<String, Boolean> columns, AnnotationStyle style) {
        Project project = selected.getProject();
        NullableNotNullManager nullability = NullableNotNullManager.getInstance(project);
        Set<String> existing = new HashSet<>(nullability.getNullables());
        existing.addAll(nullability.getNotNulls());
        for (AnnotationStyle known : AnnotationStyle.values()) {
            existing.add(known.annotation(true));
            existing.add(known.annotation(false));
        }
        JavaPsiFacade java = JavaPsiFacade.getInstance(project);
        JavaCodeStyleManager codeStyle = JavaCodeStyleManager.getInstance(project);
        int added = 0;
        int missing = 0;
        for (PsiField field : selected.getFields()) {
            Boolean allowsNull = columns.get(EntityMapping.column(field, selected));
            PsiModifierList modifiers = field.getModifierList();
            if (allowsNull == null || modifiers == null || !isReferenceField(field)
                    || hasNullability(modifiers.getAnnotations(), existing) || hasNullability(field.getType().getAnnotations(), existing)) {
                continue;
            }
            String annotation = style.annotation(allowsNull);
            if (java.findClass(annotation, field.getResolveScope()) == null) {
                missing++;
            } else {
                codeStyle.shortenClassReferences(modifiers.addAnnotation(annotation));
                added++;
            }
        }
        return new EditResult(added, missing);
    }

    private static boolean isReferenceField(PsiField field) {
        return !(field.getType() instanceof PsiPrimitiveType) && !field.hasModifierProperty(PsiModifier.STATIC)
                && !field.hasModifierProperty(PsiModifier.TRANSIENT);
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
