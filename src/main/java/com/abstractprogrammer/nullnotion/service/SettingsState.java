package com.abstractprogrammer.nullnotion.service;

import com.abstractprogrammer.nullnotion.enums.AuthenticationMode;
import com.abstractprogrammer.nullnotion.enums.DatabaseType;
import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.credentialStore.Credentials;
import com.intellij.ide.passwordSafe.PasswordSafe;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.util.xmlb.XmlSerializerUtil;
import org.jetbrains.annotations.NotNull;

@State(name = "com.abstractprogrammer.nullnotion.service.SettingsState", storages = @Storage("NullNotionSettings.xml"))
public final class SettingsState implements PersistentStateComponent<SettingsState> {
    private static final CredentialAttributes LEGACY_USER = new CredentialAttributes("NullNotion / Legacy application username");
    public String host = "";
    public String port = "";
    public AuthenticationMode authenticationMode;
    public volatile String username;
    public String databaseName;
    public DatabaseType databaseType;

    public static SettingsState getInstance() {
        return ApplicationManager.getApplication().getService(SettingsState.class);
    }

    boolean matches(DatabaseType type, String url) {
        return databaseType == type && url.equals(type.legacyUrl(host, port, databaseName));
    }

    synchronized String migrateUsername() {
        PasswordSafe safe = PasswordSafe.getInstance();
        if (username != null) {
            if (!username.isBlank()) {
                safe.set(LEGACY_USER, new Credentials(username, (String) null));
            }
            username = null;
        }
        if (databaseType == null) {
            return null;
        }
        Credentials credentials = safe.get(LEGACY_USER);
        return credentials == null ? null : credentials.getUserName();
    }

    @Override
    public @NotNull SettingsState getState() {
        return this;
    }

    @Override
    public void loadState(@NotNull SettingsState state) {
        XmlSerializerUtil.copyBean(state, this);
    }
}
