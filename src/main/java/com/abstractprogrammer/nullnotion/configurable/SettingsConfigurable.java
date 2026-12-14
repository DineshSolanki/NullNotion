package com.abstractprogrammer.nullnotion.configurable;

import com.abstractprogrammer.nullnotion.component.SettingsComponent;
import com.abstractprogrammer.nullnotion.enums.AnnotationStyle;
import com.abstractprogrammer.nullnotion.enums.AuthenticationMode;
import com.abstractprogrammer.nullnotion.model.DatabaseConnection;
import com.abstractprogrammer.nullnotion.service.ConnectionSettings;
import com.abstractprogrammer.nullnotion.service.ConnectionSettings.Configuration;
import com.abstractprogrammer.nullnotion.util.DatabaseHelper;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;

public final class SettingsConfigurable implements Configurable {
    private final Project project;
    private final ConnectionSettings settings;
    private SettingsComponent component;
    private int libraryCheck;

    public SettingsConfigurable(Project project) {
        this.project = project;
        settings = ConnectionSettings.getInstance(project);
    }

    @Override
    public String getDisplayName() {
        return "NullNotion";
    }

    @Override
    public JComponent createComponent() {
        component = new SettingsComponent(this::testConnection, this::checkLibrary);
        return component.panel();
    }

    @Override
    public JComponent getPreferredFocusedComponent() {
        return component.preferredFocus();
    }

    @Override
    public boolean isModified() {
        return !component.configuration().equals(settings.configuration()) || component.hasPasswordInput();
    }

    @Override
    public void apply() throws ConfigurationException {
        Configuration configuration = component.configuration();
        String error = component.validationError();
        if (error != null) {
            component.showConnectionStatus(error, true);
            throw new ConfigurationException(error);
        }
        String password = component.passwordInput();
        try {
            ProgressManager.getInstance().runProcessWithProgressSynchronously(
                    () -> settings.save(configuration, password), "Saving NullNotion Settings", false, project);
        } catch (IllegalArgumentException ex) {
            component.showConnectionStatus(ex.getMessage(), true);
            throw new ConfigurationException(ex.getMessage());
        }
        reset();
    }

    @Override
    public void reset() {
        Configuration configuration = settings.configuration();
        component.show(configuration);
        checkLibrary(configuration.annotationStyle());
        SettingsComponent current = component;
        DatabaseConnection connection = configuration.connection();
        if (connection.authentication() == AuthenticationMode.USER_PASSWORD && connection.validationError() == null) {
            ModalityState modality = ModalityState.stateForComponent(current.panel());
            AppExecutorUtil.getAppExecutorService().execute(() -> {
                String saved = settings.password(connection);
                if (saved != null && !saved.isEmpty()) {
                    ApplicationManager.getApplication().invokeLater(() -> {
                        if (!project.isDisposed() && component == current && settings.configuration().connection().equals(connection)) {
                            current.showSavedPassword(connection);
                        }
                    }, modality);
                }
            });
        }
    }

    @Override
    public void disposeUIResources() {
        component = null;
    }

    private void checkLibrary(AnnotationStyle style) {
        SettingsComponent current = component;
        int request = ++libraryCheck;
        current.showLibraryStatus("Checking project modules…", null);
        ReadAction.nonBlocking(() -> {
                    var modules = ModuleManager.getInstance(project).getModules();
                    JavaPsiFacade facade = JavaPsiFacade.getInstance(project);
                    List<String> missing = Arrays.stream(modules).filter(module -> {
                        GlobalSearchScope scope = GlobalSearchScope.moduleWithDependenciesAndLibrariesScope(module);
                        return facade.findClass(style.annotation(true), scope) == null
                                || facade.findClass(style.annotation(false), scope) == null;
                    }).map(module -> module.getName()).sorted().toList();
                    return new LibraryCheck(modules.length, missing);
                })
                .inSmartMode(project)
                .expireWith(project)
                .coalesceBy(this)
                .finishOnUiThread(ModalityState.stateForComponent(current.panel()), result -> {
                    if (current != component || request != libraryCheck) {
                        return;
                    }
                    if (result.modules() == 0) {
                        current.showLibraryStatus("No project modules to check", null);
                    } else if (result.missing().isEmpty()) {
                        current.showLibraryStatus("Available in all project modules", null);
                    } else {
                        String message = "Missing from %d of %d modules".formatted(result.missing().size(), result.modules());
                        current.showLibraryStatus(message, String.join(", ", result.missing()));
                    }
                }).submit(AppExecutorUtil.getAppExecutorService());
    }

    private void testConnection() {
        SettingsComponent current = component;
        String error = current.validationError();
        if (error != null) {
            current.showConnectionStatus(error, true);
            return;
        }
        DatabaseConnection configuration = current.configuration().connection();
        long draft = current.draftVersion();
        String password = current.passwordInput();
        current.showConnectionStatus("Testing connection…", false);
        ProgressManager.getInstance().run(new Task.Modal(project, "Testing NullNotion Connection", true) {
            private String failure;
            private String success;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try (Connection connection = configuration.open(password.isEmpty() ? settings.password(configuration) : password)) {
                    indicator.checkCanceled();
                    String schema = DatabaseHelper.currentSchema(connection);
                    indicator.checkCanceled();
                    success = schema == null || schema.isBlank() ? "Connected successfully." : "Connected to schema " + schema + ".";
                } catch (SQLException | IllegalArgumentException | IllegalStateException ex) {
                    failure = DatabaseHelper.describeFailure(ex);
                }
            }

            @Override
            public void onSuccess() {
                showResult(failure == null ? success : failure, failure != null);
            }

            @Override
            public void onCancel() {
                showResult("Connection test canceled.", false);
            }

            private void showResult(String message, boolean error) {
                if (component == current && current.draftVersion() == draft) {
                    current.showConnectionStatus(message, error);
                }
            }
        });
    }

    private record LibraryCheck(int modules, List<String> missing) {}
}
