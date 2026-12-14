package com.abstractprogrammer.nullnotion.service;

import com.abstractprogrammer.nullnotion.enums.AnnotationStyle;
import com.abstractprogrammer.nullnotion.enums.AuthenticationMode;
import com.abstractprogrammer.nullnotion.enums.DatabaseType;
import com.abstractprogrammer.nullnotion.enums.NamingStrategy;
import com.abstractprogrammer.nullnotion.model.DatabaseConnection;
import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.ide.passwordSafe.PasswordSafe;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.components.StoragePathMacros;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

@Service(Service.Level.PROJECT)
@State(name = "com.abstractprogrammer.nullnotion.service.ConnectionSettings",
        storages = {@Storage(StoragePathMacros.WORKSPACE_FILE), @Storage(value = "connectionSettings.xml", deprecated = true)})
public final class ConnectionSettings implements PersistentStateComponent<ConnectionSettings.State> {
    private final Project project;
    private volatile State state = new State();
    private volatile long revision;

    public ConnectionSettings(Project project) {
        this.project = project;
    }

    public static ConnectionSettings getInstance(Project project) {
        return project.getService(ConnectionSettings.class);
    }

    public static class State {
        public String connectionString;
        public String databaseName;
        public AuthenticationMode authentication;
        public String username;
        public AnnotationStyle annotationStyle;
        public NamingStrategy namingStrategy;
    }

    public record Configuration(DatabaseConnection connection, AnnotationStyle annotationStyle, NamingStrategy namingStrategy) {
        public Configuration(DatabaseConnection connection, AnnotationStyle annotationStyle) {
            this(connection, annotationStyle, NamingStrategy.EXACT);
        }
    }

    public long revision() {
        return revision;
    }

    public Configuration configuration() {
        State saved = state;
        DatabaseType type = saved.databaseName == null ? DatabaseType.PostgreSQL : DatabaseType.valueOf(saved.databaseName);
        String url = Objects.requireNonNullElse(saved.connectionString, "");
        String username = Objects.requireNonNullElse(saved.username, "");
        AuthenticationMode mode = saved.authentication;
        if (mode == null && !url.isBlank()) {
            SettingsState legacy = SettingsState.getInstance();
            if (legacy.databaseType == type && url.equals(type.legacyUrl(legacy.host, legacy.port, legacy.databaseName))) {
                mode = legacy.authenticationMode;
                username = Objects.requireNonNullElse(legacy.username, "");
            }
        }
        mode = Objects.requireNonNullElse(mode, url.isBlank() ? AuthenticationMode.USER_PASSWORD : AuthenticationMode.NONE);
        AnnotationStyle style = Objects.requireNonNullElse(saved.annotationStyle,
                url.isBlank() ? AnnotationStyle.JETBRAINS : AnnotationStyle.SPRING);
        return new Configuration(new DatabaseConnection(type, url, mode, username), style,
                Objects.requireNonNullElse(saved.namingStrategy, NamingStrategy.EXACT));
    }

    // Password Safe access can block. Call this from a background task.
    public String password(DatabaseConnection connection) {
        return connection.authentication() == AuthenticationMode.USER_PASSWORD
                ? PasswordSafe.getInstance().getPassword(credentials(connection)) : null;
    }

    // Apply the new preferences only after saving the credentials.
    public void save(Configuration configuration, String password) {
        DatabaseConnection previous = configuration().connection();
        DatabaseConnection next = configuration.connection();
        if (next.authentication() == AuthenticationMode.USER_PASSWORD) {
            if (!password.isEmpty()) {
                PasswordSafe.getInstance().setPassword(credentials(next), password);
            } else if (password(next) == null) {
                throw new IllegalArgumentException("Enter a database password.");
            }
        }
        if (previous.authentication() == AuthenticationMode.USER_PASSWORD
                && (next.authentication() != AuthenticationMode.USER_PASSWORD || !credentials(previous).equals(credentials(next)))) {
            PasswordSafe.getInstance().setPassword(credentials(previous), null);
        }
        State updated = new State();
        updated.connectionString = next.url();
        updated.databaseName = next.type().name();
        updated.authentication = next.authentication();
        updated.username = next.username();
        updated.annotationStyle = configuration.annotationStyle();
        updated.namingStrategy = configuration.namingStrategy();
        state = updated;
        revision++;
    }

    private CredentialAttributes credentials(DatabaseConnection connection) {
        return new CredentialAttributes("NullNotion / " + project.getLocationHash() + " / " + connection.url()
                + " / " + connection.username(),
                connection.username());
    }

    @Override
    public @NotNull State getState() {
        return state;
    }

    @Override
    public void loadState(@NotNull State state) {
        this.state = state;
        revision++;
    }
}
