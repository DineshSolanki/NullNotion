package com.abstractprogrammer.nullnotion.util;

import com.abstractprogrammer.nullnotion.model.DatabaseConnection;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiModifierList;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.codeStyle.JavaCodeStyleManager;
import org.jetbrains.annotations.NotNull;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;


public class AnnotationHelper {
    private static final Logger LOG = Logger.getInstance(AnnotationHelper.class);
    private static final String ENTITY_ANNOTATION = "javax.persistence.Entity";
    private static final String COLUMN_ANNOTATION = "javax.persistence.Column";
    private static final String TABLE_ANNOTATION = "javax.persistence.Table";
    private static final String JOIN_COLUMN_ANNOTATION = "javax.persistence.JoinColumn";
    private static final String NULLABLE_ANNOTATION = "org.springframework.lang.Nullable";
    private static final String NON_NULL_ANNOTATION = "org.springframework.lang.NonNull";

    public static boolean isEntity(PsiClass psiClass) {
        return psiClass.hasAnnotation(ENTITY_ANNOTATION);
    }

    public void processAnnotations(Project project, List<SmartPsiElementPointer<PsiClass>> entities) {
        Optional<DatabaseConnection> connectionProperties = DatabaseHelper.getConnectionProperties(project);
        if (connectionProperties.isEmpty()) {
            Messages.showErrorDialog(project, "No database connection properties found", "Connection Error");
            return;
        }
        DatabaseConnection databaseConnection = connectionProperties.get();
        ProgressManager.getInstance().run(new Task.Backgroundable(project, "Processing null notion annotations", true) {
            private int processedFiles;
            private String connectionError;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                indicator.setText("Connecting to the database");
                try {
                    Optional<Connection> connectionOptional = DatabaseHelper.getDatabaseDriver(project, databaseConnection);
                    if (connectionOptional.isEmpty()) {
                        connectionError = "Could not create connection";
                        return;
                    }
                    try (Connection connection = connectionOptional.get()) {
                        DatabaseMetaData metaData = connection.getMetaData();
                        indicator.setIndeterminate(false);
                        for (int index = 0; index < entities.size(); index++) {
                            indicator.checkCanceled();
                            indicator.setText(String.format("Processing file %d of %d", index + 1, entities.size()));
                            processFile(entities.get(index), metaData, indicator);
                            indicator.setFraction((index + 1.0) / entities.size());
                        }
                    }
                } catch (IllegalArgumentException | SQLException ex) {
                    LOG.warn("NullNotion database processing stopped", ex);
                    connectionError = ex.toString();
                }
            }

            private void processFile(SmartPsiElementPointer<PsiClass> entity, DatabaseMetaData metaData,
                                     ProgressIndicator indicator) {
                String tableName = ReadAction.compute(() -> {
                    PsiClass selectedClass = entity.getElement();
                    return selectedClass == null || DumbService.isDumb(project) || !isEntity(selectedClass)
                            ? null : getNameFromAnnotation(selectedClass.getAnnotation(TABLE_ANNOTATION));
                });
                if (tableName == null) {
                    return;
                }

                Map<String, String> columnInfo;
                try {
                    columnInfo = readColumns(metaData, tableName, indicator);
                } catch (SQLException ex) {
                    LOG.warn("Could not read columns for table " + tableName, ex);
                    return;
                }
                indicator.checkCanceled();
                ApplicationManager.getApplication().invokeAndWait(() -> {
                    if (project.isDisposed() || indicator.isCanceled() || DumbService.isDumb(project)) {
                        return;
                    }
                    WriteCommandAction.writeCommandAction(project).withName("Process NullNotion").run(() -> {
                        PsiClass selectedClass = entity.getElement();
                        if (selectedClass != null && selectedClass.getContainingFile() instanceof PsiJavaFile
                                && selectedClass.getContainingFile().isWritable() && isEntity(selectedClass)
                                && tableName.equals(getNameFromAnnotation(selectedClass.getAnnotation(TABLE_ANNOTATION)))) {
                            applyAnnotations(project, selectedClass, columnInfo);
                            saveDocument(project, (PsiJavaFile) selectedClass.getContainingFile());
                            processedFiles++;
                        }
                    });
                }, indicator.getModalityState());
            }

            @Override
            public void onSuccess() {
                if (project.isDisposed()) {
                    return;
                }
                String summary = String.format("Processed %d of %d eligible Java files.", processedFiles, entities.size());
                if (connectionError != null) {
                    Messages.showErrorDialog(project, summary + "\n" + connectionError, "NullNotion Database Error");
                    return;
                }
                NotificationType type = processedFiles == entities.size() ? NotificationType.INFORMATION : NotificationType.WARNING;
                NotificationGroupManager.getInstance().getNotificationGroup("NullNotion")
                        .createNotification("NullNotion", summary, type)
                        .notify(project);
            }
        });
    }

    /**
     * Synchronizes pending PSI edits with the editor document.
     */
    private static void saveDocument(Project project, PsiJavaFile psiJavaFile) {
        PsiDocumentManager psiDocumentManager = PsiDocumentManager.getInstance(project);
        Document document = psiDocumentManager.getDocument(psiJavaFile);
        if (document != null && psiDocumentManager.isDocumentBlockedByPsi(document)) {
            psiDocumentManager.doPostponedOperationsAndUnblockDocument(document);
            psiDocumentManager.commitDocument(document);
        }
    }

    private static Map<String, String> readColumns(DatabaseMetaData metaData, String tableName,
                                                   ProgressIndicator indicator) throws SQLException {
        Map<String, String> columnInfo = new HashMap<>();
        try (ResultSet resultSet = metaData.getColumns(null, null, tableName, null)) {
            while (resultSet.next()) {
                indicator.checkCanceled();
                String columnName = resultSet.getString("COLUMN_NAME");
                String isNullable = resultSet.getString("IS_NULLABLE");
                columnInfo.put(columnName, isNullable);
            }
        }
        return columnInfo;
    }

    private static void applyAnnotations(Project project, PsiClass selectedClass, Map<String, String> columnInfo) {
        JavaCodeStyleManager codeStyle = JavaCodeStyleManager.getInstance(project);
        for (PsiField field : selectedClass.getFields()) {
            if (!field.hasAnnotation(COLUMN_ANNOTATION) && !field.hasAnnotation(JOIN_COLUMN_ANNOTATION)) {
                continue;
            }
            String fieldName = getFieldName(field);
            if (columnInfo.containsKey(fieldName)) {
                String annotation = "NO".equals(columnInfo.get(fieldName)) ? NON_NULL_ANNOTATION : NULLABLE_ANNOTATION;
                PsiModifierList modifierList = field.getModifierList();
                if (modifierList != null && !modifierList.hasAnnotation(annotation)) {
                    codeStyle.shortenClassReferences(modifierList.addAnnotation(annotation));
                }
            }
        }
    }

    /**
     * gets the name of the field from the annotation
     *
     * @param field the field to get the name from
     * @return the name of the field
     */
    private static String getFieldName(@NotNull PsiField field) {
        String fieldName = field.getName();
        PsiAnnotation fieldAnnotation = field.getAnnotation(COLUMN_ANNOTATION);
        if (fieldAnnotation != null) {
            fieldName = getNameFromAnnotation(fieldAnnotation);
        } else {
            fieldAnnotation = field.getAnnotation(JOIN_COLUMN_ANNOTATION);
            if (fieldAnnotation != null) {
                fieldName = getNameFromAnnotation(fieldAnnotation);
            }
        }
        return fieldName;
    }

    /**
     * Extracts the name attribute from the annotation
     *
     * @param annotation the annotation to extract the name from
     * @return the name attribute value
     */
    private static String getNameFromAnnotation(PsiAnnotation annotation) {
        String stringValue = "";
        if (annotation != null) {
            PsiAnnotationMemberValue nameValuePair = annotation.findDeclaredAttributeValue("name");
            if (nameValuePair != null) {
                //check if it's a literal
                if (nameValuePair instanceof PsiLiteralExpression) {
                    Object value = ((PsiLiteralExpression) nameValuePair).getValue();
                    if (value != null) {
                        stringValue = value.toString();
                    }
                }
                //or reference to a constant
                else if (nameValuePair instanceof PsiReferenceExpression) {
                    PsiElement qualifier = ((PsiReferenceExpression) nameValuePair).getQualifier();
                    if (qualifier != null) {
                        stringValue = qualifier.getText();
                    }
                }
            }
        }
        return stringValue.replaceAll("\"", "");
    }

}
