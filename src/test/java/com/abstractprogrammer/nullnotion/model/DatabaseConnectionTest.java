package com.abstractprogrammer.nullnotion.model;

import com.abstractprogrammer.nullnotion.enums.AuthenticationMode;
import com.abstractprogrammer.nullnotion.enums.DatabaseType;
import org.junit.Test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class DatabaseConnectionTest {
    @Test
    public void checksDriverAndKeepsPasswordsOutsideJdbcUrls() {
        assertNull(new DatabaseConnection(DatabaseType.PostgreSQL, "jdbc:postgresql://localhost:5432/app?sslmode=require",
                AuthenticationMode.USER_PASSWORD, "reader").validationError());
        assertNotNull(new DatabaseConnection(DatabaseType.MySQL, "jdbc:postgresql://localhost:5432/app",
                AuthenticationMode.NONE, "").validationError());
        assertNotNull(new DatabaseConnection(DatabaseType.MSSQL, "jdbc:sqlserver://localhost;password=example",
                AuthenticationMode.NONE, "").validationError());
        assertNotNull(new DatabaseConnection(DatabaseType.Oracle, "jdbc:oracle:thin:reader/example@localhost:1521:app",
                AuthenticationMode.NONE, "").validationError());
        assertNotNull(new DatabaseConnection(DatabaseType.PostgreSQL, "jdbc:postgresql://localhost:5432/app",
                AuthenticationMode.USER_PASSWORD, " ").validationError());
    }
}
