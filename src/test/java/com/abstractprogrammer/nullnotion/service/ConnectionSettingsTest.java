package com.abstractprogrammer.nullnotion.service;

import com.abstractprogrammer.nullnotion.enums.AnnotationStyle;
import com.abstractprogrammer.nullnotion.enums.AuthenticationMode;
import com.abstractprogrammer.nullnotion.enums.DatabaseType;
import com.abstractprogrammer.nullnotion.model.DatabaseConnection;
import com.abstractprogrammer.nullnotion.service.ConnectionSettings.Configuration;
import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.ide.passwordSafe.PasswordSafe;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.concurrent.TimeUnit;

public class ConnectionSettingsTest extends BasePlatformTestCase {
    private static final String URL = "jdbc:postgresql://localhost:5432/app";
    private static final String USER = "test-reader";
    private static final String PASSWORD = "test-secret";

    public void testMigratesPreviousPasswordAndRemovesPlaintextUsername() throws Exception {
        DatabaseConnection connection = connection(AuthenticationMode.USER_PASSWORD, USER);
        ConnectionSettings settings = new ConnectionSettings(getProject());
        var old = new ConnectionSettings.State();
        old.connectionString = connection.url();
        old.databaseName = connection.type().name();
        old.authentication = connection.authentication();
        old.username = USER;
        settings.loadState(old);
        String projectId = getProject().getLocationHash();
        var oldKey = new CredentialAttributes("NullNotion / " + projectId + " / " + URL + " / " + USER, USER);

        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            PasswordSafe safe = PasswordSafe.getInstance();
            safe.setPassword(oldKey, PASSWORD);
            try {
                assertEquals(connection, settings.read().configuration().connection());
                assertNull(settings.getState().username);
                assertNull(safe.getPassword(oldKey));

                ConnectionSettings reopened = new ConnectionSettings(getProject());
                reopened.loadState(settings.getState());
                assertEquals(connection, reopened.read().configuration().connection());
                assertEquals(PASSWORD, reopened.password(connection));
                assertNull(reopened.password(connection.withUsername("other-user")));
                return null;
            } finally {
                settings.save(configuration(connection(AuthenticationMode.NONE, "")), "");
                safe.set(oldKey, null);
            }
        }).get(20, TimeUnit.SECONDS);
    }

    public void testUsernameOnlyAndClearingCredentials() throws Exception {
        ConnectionSettings settings = new ConnectionSettings(getProject());
        DatabaseConnection userOnly = connection(AuthenticationMode.USER, USER);
        DatabaseConnection noAuth = connection(AuthenticationMode.NONE, "");
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                settings.save(configuration(userOnly), "");
                assertNull(settings.getState().username);
                assertEquals(userOnly, settings.read().configuration().connection());
                assertNull(settings.read().password());

                settings.save(configuration(noAuth), "");
                settings.getState().authentication = AuthenticationMode.USER;
                assertEquals("", settings.read().configuration().connection().username());
                return null;
            } finally {
                settings.save(configuration(noAuth), "");
            }
        }).get(20, TimeUnit.SECONDS);
    }

    private static DatabaseConnection connection(AuthenticationMode mode, String username) {
        return new DatabaseConnection(DatabaseType.PostgreSQL, URL, mode, username);
    }

    private static Configuration configuration(DatabaseConnection connection) {
        return new Configuration(connection, AnnotationStyle.JETBRAINS);
    }
}
