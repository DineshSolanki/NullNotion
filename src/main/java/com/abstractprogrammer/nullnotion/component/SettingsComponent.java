package com.abstractprogrammer.nullnotion.component;

import com.abstractprogrammer.nullnotion.enums.AnnotationStyle;
import com.abstractprogrammer.nullnotion.enums.AuthenticationMode;
import com.abstractprogrammer.nullnotion.enums.DatabaseType;
import com.abstractprogrammer.nullnotion.model.DatabaseConnection;
import com.abstractprogrammer.nullnotion.service.ConnectionSettings.Configuration;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPasswordField;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.util.Arrays;

public final class SettingsComponent {
    private final ComboBox<DatabaseType> databaseType = new ComboBox<>(DatabaseType.values());
    private final JBTextField url = new JBTextField(36);
    private final JBLabel urlExample = new JBLabel();
    private final ComboBox<AuthenticationMode> authentication = new ComboBox<>(AuthenticationMode.values());
    private final JBTextField username = new JBTextField();
    private final JBPasswordField password = new JBPasswordField();
    private final ComboBox<AnnotationStyle> annotationStyle = new ComboBox<>(AnnotationStyle.values());
    private final JPanel panel;

    public SettingsComponent(Runnable testConnection) {
        JButton test = new JButton("Test Connection");
        test.addActionListener(event -> testConnection.run());
        password.getEmptyText().setText("Leave blank to keep the saved password");
        panel = FormBuilder.createFormBuilder()
                .addLabeledComponent("Database:", databaseType)
                .addLabeledComponent("JDBC URL:", url)
                .addComponentToRightColumn(urlExample)
                .addLabeledComponent("Authentication:", authentication)
                .addLabeledComponent("Username:", username)
                .addLabeledComponent("Password:", password)
                .addLabeledComponent("Nullability annotations:", annotationStyle)
                .addComponentToRightColumn(test)
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
        databaseType.addActionListener(event -> updateFields());
        authentication.addActionListener(event -> updateFields());
        updateFields();
    }

    public JPanel panel() {
        return panel;
    }

    public JComponent preferredFocus() {
        return url;
    }

    public Configuration configuration() {
        AuthenticationMode mode = (AuthenticationMode) authentication.getSelectedItem();
        String user = mode == AuthenticationMode.USER || mode == AuthenticationMode.USER_PASSWORD ? username.getText().trim() : "";
        return new Configuration(new DatabaseConnection((DatabaseType) databaseType.getSelectedItem(),
                url.getText().trim(), mode, user), (AnnotationStyle) annotationStyle.getSelectedItem());
    }

    public boolean hasPasswordInput() {
        char[] value = password.getPassword();
        try {
            return value.length != 0;
        } finally {
            Arrays.fill(value, '\0');
        }
    }

    public String passwordInput() {
        char[] value = password.getPassword();
        try {
            return new String(value);
        } finally {
            Arrays.fill(value, '\0');
        }
    }

    public void show(Configuration configuration) {
        DatabaseConnection connection = configuration.connection();
        databaseType.setSelectedItem(connection.type());
        url.setText(connection.url());
        authentication.setSelectedItem(connection.authentication());
        username.setText(connection.username());
        password.setText("");
        annotationStyle.setSelectedItem(configuration.annotationStyle());
        updateFields();
    }

    private void updateFields() {
        DatabaseType type = (DatabaseType) databaseType.getSelectedItem();
        AuthenticationMode mode = (AuthenticationMode) authentication.getSelectedItem();
        urlExample.setText("Example: " + type.getExampleUrl());
        username.setEnabled(mode == AuthenticationMode.USER || mode == AuthenticationMode.USER_PASSWORD);
        password.setEnabled(mode == AuthenticationMode.USER_PASSWORD);
    }
}
