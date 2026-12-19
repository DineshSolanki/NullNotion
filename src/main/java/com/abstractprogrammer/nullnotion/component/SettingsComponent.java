package com.abstractprogrammer.nullnotion.component;

import com.abstractprogrammer.nullnotion.enums.AnnotationStyle;
import com.abstractprogrammer.nullnotion.enums.AuthenticationMode;
import com.abstractprogrammer.nullnotion.enums.DatabaseType;
import com.abstractprogrammer.nullnotion.enums.NamingStrategy;
import com.abstractprogrammer.nullnotion.model.BasicAddress;
import com.abstractprogrammer.nullnotion.model.DatabaseConnection;
import com.abstractprogrammer.nullnotion.service.ConnectionSettings.Configuration;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPasswordField;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import java.util.Arrays;
import java.util.function.Consumer;

public final class SettingsComponent {
    private final ComboBox<DatabaseType> databaseType = new ComboBox<>(DatabaseType.values());
    private final JBCheckBox advanced = new JBCheckBox("Use JDBC URL");
    private final JBTextField host = new JBTextField();
    private final JBTextField port = new JBTextField();
    private final JBTextField database = new JBTextField();
    private final JBTextField url = new JBTextField();
    private final ComboBox<AuthenticationMode> authentication = new ComboBox<>(AuthenticationMode.values());
    private final JBTextField username = new JBTextField();
    private final JBPasswordField password = new JBPasswordField();
    private final JBLabel authenticationHelp = new JBLabel("Set authentication options in the JDBC URL.");
    private final ComboBox<AnnotationStyle> annotationStyle = new ComboBox<>(AnnotationStyle.values());
    private final ComboBox<NamingStrategy> namingStrategy = new ComboBox<>(NamingStrategy.values());
    private final JBLabel annotationExample = new JBLabel();
    private final JBLabel libraryStatus = new JBLabel();
    private final JBLabel status = new JBLabel();
    private final JBLabel hostLabel = label("Host:", host);
    private final JBLabel portLabel = label("Port:", port);
    private final JBLabel databaseLabel = label("Database name:", database);
    private final JBLabel urlLabel = label("JDBC URL:", url);
    private final JBLabel usernameLabel = label("Username:", username);
    private final JBLabel passwordLabel = label("Password:", password);
    private final JBScrollPane panel;
    private boolean resetting;
    private DatabaseConnection savedPasswordFor;
    private long draftVersion;

    public SettingsComponent(Runnable testConnection, Runnable downloadDriver, Consumer<AnnotationStyle> checkLibrary) {
        JButton test = new JButton("Test Connection");
        test.addActionListener(event -> testConnection.run());
        JButton download = new JButton("Download Driver");
        download.setToolTipText("Get the selected JDBC driver from Maven Central");
        download.addActionListener(event -> downloadDriver.run());
        JPanel connectionActions = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING, JBUI.scale(6), 0));
        connectionActions.add(download);
        connectionActions.add(test);

        JPanel form = FormBuilder.createFormBuilder()
                .addComponent(new TitledSeparator("Database Connection"))
                .addLabeledComponent("Database:", databaseType)
                .addComponentToRightColumn(advanced)
                .addLabeledComponent(hostLabel, host)
                .addLabeledComponent(portLabel, port)
                .addLabeledComponent(databaseLabel, database)
                .addLabeledComponent(urlLabel, url)
                .addLabeledComponent("Authentication:", authentication)
                .addLabeledComponent(usernameLabel, username)
                .addLabeledComponent(passwordLabel, password)
                .addComponentToRightColumn(authenticationHelp)
                .addComponentToRightColumn(connectionActions)
                .addComponentToRightColumn(status)
                .addComponent(new TitledSeparator("Annotations"), JBUI.scale(12))
                .addLabeledComponent("Library:", annotationStyle)
                .addComponentToRightColumn(annotationExample)
                .addComponentToRightColumn(libraryStatus)
                .addLabeledComponent("Implicit names:", namingStrategy)
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
        form.setBorder(JBUI.Borders.empty(8));
        panel = new JBScrollPane(form);
        panel.setBorder(JBUI.Borders.empty());
        status.getAccessibleContext().setAccessibleName("Database connection status");
        libraryStatus.getAccessibleContext().setAccessibleName("Annotation library status");

        databaseType.addActionListener(event -> {
            if (!resetting) {
                BasicAddress defaults = BasicAddress.defaults(type(), "");
                port.setText(defaults.port());
                if (!type().accepts(url.getText())) {
                    url.setText("");
                }
                connectionChanged();
            }
        });
        advanced.addActionListener(event -> {
            if (advanced.isSelected()) {
                if (basic().validationError() == null && url.getText().isBlank()) {
                    url.setText(basic().url(type()));
                }
            } else {
                BasicAddress parsed = BasicAddress.parse(type(), url.getText().trim());
                if (parsed != null) {
                    showAddress(parsed);
                    url.setText("");
                }
            }
            connectionChanged();
        });
        authentication.addActionListener(event -> connectionChanged());
        DocumentAdapter changed = new DocumentAdapter() {
            @Override
            protected void textChanged(DocumentEvent event) {
                connectionChanged();
            }
        };
        for (var field : Arrays.asList(host, port, database, url, username, password)) {
            field.getDocument().addDocumentListener(changed);
        }
        annotationStyle.addActionListener(event -> {
            if (!resetting) {
                updateAnnotationExample();
                checkLibrary.accept((AnnotationStyle) annotationStyle.getSelectedItem());
            }
        });
        showAddress(BasicAddress.defaults(type(), ""));
        updateFields();
        updateAnnotationExample();
    }

    public JComponent panel() {
        return panel;
    }

    public JComponent preferredFocus() {
        return advanced.isSelected() ? url : host;
    }

    public long draftVersion() {
        return draftVersion;
    }

    public Configuration configuration() {
        AuthenticationMode mode = mode();
        String user = usesUsername() ? username.getText().trim() : "";
        BasicAddress address = basic();
        String connectionUrl = advanced.isSelected() ? url.getText().trim()
                : address.validationError() == null ? address.url(type()) : "";
        return new Configuration(new DatabaseConnection(type(), connectionUrl, mode, user),
                (AnnotationStyle) annotationStyle.getSelectedItem(), (NamingStrategy) namingStrategy.getSelectedItem());
    }

    public String validationError() {
        if (!advanced.isSelected()) {
            String error = basic().validationError();
            if (error != null) {
                return error;
            }
        }
        return configuration().connection().validationError();
    }

    public boolean hasPasswordInput() {
        char[] value = password.getPassword();
        try {
            return mode() == AuthenticationMode.USER_PASSWORD && value.length != 0;
        } finally {
            Arrays.fill(value, '\0');
        }
    }

    public String passwordInput() {
        if (mode() != AuthenticationMode.USER_PASSWORD) {
            return "";
        }
        char[] value = password.getPassword();
        try {
            return new String(value);
        } finally {
            Arrays.fill(value, '\0');
        }
    }

    public void show(Configuration configuration) {
        resetting = true;
        try {
            DatabaseConnection connection = configuration.connection();
            databaseType.setSelectedItem(connection.type());
            BasicAddress parsed = BasicAddress.parse(connection.type(), connection.url());
            boolean custom = parsed == null && !connection.url().isBlank();
            advanced.setSelected(custom);
            showAddress(parsed == null ? BasicAddress.defaults(connection.type(), "") : parsed);
            url.setText(custom ? connection.url() : "");
            authentication.setSelectedItem(connection.authentication());
            username.setText(connection.username());
            password.setText("");
            savedPasswordFor = null;
            annotationStyle.setSelectedItem(configuration.annotationStyle());
            namingStrategy.setSelectedItem(configuration.namingStrategy());
        } finally {
            resetting = false;
        }
        connectionChanged();
        updateAnnotationExample();
    }

    public void showSavedPassword(DatabaseConnection connection) {
        savedPasswordFor = connection;
        updatePasswordHint();
    }

    public void restoreUsername(DatabaseConnection expected, String savedUsername) {
        if (expected.equals(configuration().connection())) {
            username.setText(savedUsername);
        }
    }

    public void showConnectionStatus(String message, boolean error) {
        status.setText(message == null ? "" : message);
        status.setIcon(message == null ? null : error ? AllIcons.General.Error : AllIcons.General.Information);
        status.setToolTipText(message);
    }

    public void showLibraryStatus(String message, String details) {
        libraryStatus.setText(message);
        libraryStatus.setToolTipText(details);
    }

    private void connectionChanged() {
        if (!resetting) {
            draftVersion++;
            showConnectionStatus(null, false);
            updateFields();
        }
    }

    private void updateFields() {
        boolean custom = advanced.isSelected();
        boolean managed = mode() == AuthenticationMode.OS_CREDENTIALS;
        showRow(hostLabel, host, !custom);
        showRow(portLabel, port, !custom);
        showRow(databaseLabel, database, !custom);
        databaseLabel.setText(type() == DatabaseType.Oracle ? "Service name:" : "Database name:");
        showRow(urlLabel, url, custom);
        url.setToolTipText(type().getExampleUrl());
        url.getEmptyText().setText(type().getExampleUrl());
        showRow(usernameLabel, username, usesUsername());
        showRow(passwordLabel, password, mode() == AuthenticationMode.USER_PASSWORD);
        authenticationHelp.setVisible(managed);
        updatePasswordHint();
    }

    private void updatePasswordHint() {
        boolean saved = savedPasswordFor != null && savedPasswordFor.equals(configuration().connection());
        password.getEmptyText().setText(saved ? "Saved password available" : "Enter password");
    }

    private void updateAnnotationExample() {
        AnnotationStyle style = (AnnotationStyle) annotationStyle.getSelectedItem();
        String nonNull = style.annotation(false);
        annotationExample.setText("@Nullable String nickname  ·  @" + nonNull.substring(nonNull.lastIndexOf('.') + 1) + " String email");
    }

    private void showAddress(BasicAddress address) {
        host.setText(address.host());
        port.setText(address.port());
        database.setText(address.database());
    }

    private BasicAddress basic() {
        return new BasicAddress(host.getText().trim(), port.getText().trim(), database.getText().trim());
    }

    private DatabaseType type() {
        return (DatabaseType) databaseType.getSelectedItem();
    }

    private AuthenticationMode mode() {
        return (AuthenticationMode) authentication.getSelectedItem();
    }

    private boolean usesUsername() {
        return mode().usesUsername();
    }

    private static JBLabel label(String text, JComponent field) {
        JBLabel label = new JBLabel(text);
        label.setLabelFor(field);
        return label;
    }

    private static void showRow(JComponent label, JComponent field, boolean visible) {
        label.setVisible(visible);
        field.setVisible(visible);
    }
}
