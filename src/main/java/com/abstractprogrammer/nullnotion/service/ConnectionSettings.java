package com.abstractprogrammer.nullnotion.service;

import com.abstractprogrammer.nullnotion.enums.AnnotationStyle;
import com.abstractprogrammer.nullnotion.enums.AuthenticationMode;
import com.abstractprogrammer.nullnotion.enums.DatabaseType;
import com.abstractprogrammer.nullnotion.enums.NamingStrategy;
import com.abstractprogrammer.nullnotion.model.DatabaseConnection;
import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.credentialStore.Credentials;
import com.intellij.ide.passwordSafe.PasswordSafe;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.components.StoragePathMacros;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

@Service(Service.Level.PROJECT)
@State(name = "com.abstractprogrammer.nullnotion.service.ConnectionSettings",
        storages = {@Storage(StoragePathMacros.WORKSPACE_FILE), @Storage(value = "connectionSettings.xml", deprecated = true)})
public final class ConnectionSettings implements PersistentStateComponent<ConnectionSettings.State> {
    private final String credentialPrefix;
    private final String legacyPrefix;
    private volatile State state = new State();
    private volatile long revision;

    public ConnectionSettings(Project project) {
        String projectId = project.getLocationHash();
        credentialPrefix = "NullNotion / Project credentials / " + projectId + " / ";
        legacyPrefix = "NullNotion / " + projectId + " / ";
    }

    public static ConnectionSettings getInstance(Project project) {
        return project.getService(ConnectionSettings.class);
    }

    public static class State {
        public String connectionString;
        public String databaseName;
        public AuthenticationMode authentication;
        public String username; // Read only for migration from older releases.
        public AnnotationStyle annotationStyle;
        public NamingStrategy namingStrategy;
    }

    public record Configuration(DatabaseConnection connection, AnnotationStyle annotationStyle, NamingStrategy namingStrategy) {
        public Configuration(DatabaseConnection connection, AnnotationStyle annotationStyle) {
            this(connection, annotationStyle, NamingStrategy.EXACT);
        }

        Configuration withUsername(String username) {
            return new Configuration(connection.withUsername(username), annotationStyle, namingStrategy);
        }
    }

    public record SavedConnection(Configuration configuration, String password) {}

    public long revision() {
        return revision;
    }

    public Configuration configuration() {
        return configuration(state);
    }

    private static Configuration configuration(State saved) {
        DatabaseType type = saved.databaseName == null ? DatabaseType.PostgreSQL : DatabaseType.valueOf(saved.databaseName);
        String url = Objects.requireNonNullElse(saved.connectionString, "");
        AuthenticationMode mode = saved.authentication;
        if (mode == null && !url.isBlank()) {
            SettingsState legacy = SettingsState.getInstance();
            if (legacy.matches(type, url)) {
                mode = legacy.authenticationMode;
            }
        }
        mode = Objects.requireNonNullElse(mode, url.isBlank() ? AuthenticationMode.USER_PASSWORD : AuthenticationMode.NONE);
        AnnotationStyle style = Objects.requireNonNullElse(saved.annotationStyle,
                url.isBlank() ? AnnotationStyle.JETBRAINS : AnnotationStyle.SPRING);
        return new Configuration(new DatabaseConnection(type, url, mode, ""), style,
                Objects.requireNonNullElse(saved.namingStrategy, NamingStrategy.EXACT));
    }

    // Password Safe access can block. Call from a background task.
    public synchronized SavedConnection read() {
        State saved = state;
        Configuration configuration = configuration(saved);
        DatabaseConnection connection = configuration.connection();
        SettingsState legacy = SettingsState.getInstance();
        String legacyUsername = legacy.migrateUsername();
        if (!connection.authentication().usesUsername() || connection.url().isBlank()) {
            if (saved.username != null) {
                state = preferences(configuration);
            }
            return new SavedConnection(configuration, null);
        }

        PasswordSafe safe = PasswordSafe.getInstance();
        CredentialAttributes credentialKey = credentialKey(connection);
        Credentials credentials = safe.get(credentialKey);
        String oldUsername = saved.username;
        if (oldUsername == null && saved.authentication == null && legacy.matches(connection.type(), connection.url())) {
            oldUsername = legacyUsername;
        }
        if (oldUsername != null && !oldUsername.isBlank()) {
            CredentialAttributes oldKey = new CredentialAttributes(legacyPrefix + connection.url() + " / " + oldUsername, oldUsername);
            if (credentials == null || !oldUsername.equals(credentials.getUserName())) {
                String oldPassword = connection.authentication() == AuthenticationMode.USER_PASSWORD
                        ? safe.getPassword(oldKey) : null;
                credentials = new Credentials(oldUsername, oldPassword);
                safe.set(credentialKey, credentials);
            }
            state = preferences(configuration);
            safe.set(oldKey, null);
        } else if (saved.username != null) {
            state = preferences(configuration);
        }
        String username = credentials == null ? "" : Objects.requireNonNullElse(credentials.getUserName(), "");
        String password = credentials == null || connection.authentication() != AuthenticationMode.USER_PASSWORD
                ? null : credentials.getPasswordAsString();
        return new SavedConnection(configuration.withUsername(username), password);
    }

    public synchronized String password(DatabaseConnection draft) {
        if (draft.authentication() != AuthenticationMode.USER_PASSWORD) {
            return null;
        }
        SavedConnection saved = read();
        return draft.equals(saved.configuration().connection()) ? saved.password() : null;
    }

    public synchronized void save(Configuration configuration, String password) {
        SavedConnection previous = read();
        DatabaseConnection next = configuration.connection();
        PasswordSafe safe = PasswordSafe.getInstance();
        CredentialAttributes nextKey = credentialKey(next);
        if (next.authentication().usesUsername()) {
            String nextPassword = null;
            if (next.authentication() == AuthenticationMode.USER_PASSWORD) {
                nextPassword = password.isEmpty() && next.equals(previous.configuration().connection())
                        ? previous.password() : password;
                if (nextPassword == null || nextPassword.isEmpty()) {
                    throw new IllegalArgumentException("Enter a database password.");
                }
            }
            safe.set(nextKey, new Credentials(next.username(), nextPassword));
        } else {
            safe.set(nextKey, null);
        }
        state = preferences(configuration);
        revision++;
        DatabaseConnection oldConnection = previous.configuration().connection();
        CredentialAttributes oldKey = credentialKey(oldConnection);
        if (oldConnection.authentication().usesUsername() && !oldKey.equals(nextKey)) {
            safe.set(oldKey, null);
        }
    }

    private CredentialAttributes credentialKey(DatabaseConnection connection) {
        try {
            byte[] endpoint = (connection.type().name() + "\n" + connection.url()).getBytes(StandardCharsets.UTF_8);
            String id = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(endpoint));
            return new CredentialAttributes(credentialPrefix + id);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static State preferences(Configuration configuration) {
        DatabaseConnection connection = configuration.connection();
        State updated = new State();
        updated.connectionString = connection.url();
        updated.databaseName = connection.type().name();
        updated.authentication = connection.authentication();
        updated.annotationStyle = configuration.annotationStyle();
        updated.namingStrategy = configuration.namingStrategy();
        return updated;
    }

    @Override
    public @NotNull State getState() {
        return state;
    }

    @Override
    public synchronized void loadState(@NotNull State state) {
        this.state = state;
        revision++;
    }
}
