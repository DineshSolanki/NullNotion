package com.abstractprogrammer.nullnotion.model;

import com.abstractprogrammer.nullnotion.enums.AuthenticationMode;
import com.abstractprogrammer.nullnotion.enums.DatabaseType;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class DatabaseConnectionTest {
    @Test
    public void roundTripsBasicUrlsForEveryDriver() {
        for (DatabaseType type : DatabaseType.values()) {
            BasicAddress address = BasicAddress.parse(type, type.getExampleUrl());
            assertNotNull(address);
            assertEquals(type.getExampleUrl(), address.url(type));
        }
        String ipv6 = "jdbc:postgresql://[::1]:5432/database";
        assertEquals(ipv6, BasicAddress.parse(DatabaseType.PostgreSQL, ipv6).url(DatabaseType.PostgreSQL));
    }

    @Test
    public void retainsAdvancedUrlOptionsAndRejectsInvalidBasicFields() {
        assertNull(BasicAddress.parse(DatabaseType.PostgreSQL, "jdbc:postgresql://localhost:5432/app?sslmode=require"));
        assertNull(BasicAddress.parse(DatabaseType.Oracle, "jdbc:oracle:thin:@localhost:1521:app"));
        assertNotNull(new BasicAddress("localhost", "65536", "app").validationError());
        assertNotNull(new BasicAddress("localhost", "5432", "app?sslmode=disable").validationError());
    }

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
