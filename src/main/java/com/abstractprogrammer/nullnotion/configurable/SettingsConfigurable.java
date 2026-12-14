package com.abstractprogrammer.nullnotion.configurable;

import com.abstractprogrammer.nullnotion.component.SettingsComponent;
import com.abstractprogrammer.nullnotion.model.DatabaseConnection;
import com.abstractprogrammer.nullnotion.service.ConnectionSettings;
import com.abstractprogrammer.nullnotion.service.ConnectionSettings.Configuration;
import com.abstractprogrammer.nullnotion.util.DatabaseHelper;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import java.sql.Connection;
import java.sql.SQLException;

public final class SettingsConfigurable implements Configurable {
    private final Project project;
    private final ConnectionSettings settings;
    private SettingsComponent component;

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
        component = new SettingsComponent(this::testConnection);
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
        String error = configuration.connection().validationError();
        if (error != null) {
            throw new ConfigurationException(error);
        }
        String password = component.passwordInput();
        try {
            ProgressManager.getInstance().runProcessWithProgressSynchronously(
                    () -> settings.save(configuration, password), "Saving NullNotion Settings", false, project);
        } catch (IllegalArgumentException ex) {
            throw new ConfigurationException(ex.getMessage());
        }
        reset();
    }

    @Override
    public void reset() {
        component.show(settings.configuration());
    }

    @Override
    public void disposeUIResources() {
        component = null;
    }

    private void testConnection() {
        DatabaseConnection configuration = component.configuration().connection();
        String error = configuration.validationError();
        if (error != null) {
            Messages.showErrorDialog(project, error, "NullNotion Connection");
            return;
        }
        String password = component.passwordInput();
        ProgressManager.getInstance().run(new Task.Modal(project, "Testing NullNotion Connection", true) {
            private String failure;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try (Connection ignored = configuration.open(password.isEmpty() ? settings.password(configuration) : password)) {
                    indicator.checkCanceled();
                } catch (SQLException | IllegalArgumentException | IllegalStateException ex) {
                    failure = DatabaseHelper.describeFailure(ex);
                }
            }

            @Override
            public void onSuccess() {
                if (failure == null) {
                    Messages.showInfoMessage(project, "Connected successfully.", "NullNotion Connection");
                } else {
                    Messages.showErrorDialog(project, failure, "NullNotion Connection");
                }
            }
        });
    }
}
