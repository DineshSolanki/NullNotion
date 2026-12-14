package com.abstractprogrammer.nullnotion.model;

import com.abstractprogrammer.nullnotion.enums.AuthenticationMode;
import com.abstractprogrammer.nullnotion.enums.DatabaseType;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;
import java.util.regex.Pattern;

public record DatabaseConnection(DatabaseType type, String url, AuthenticationMode authentication, String username) {
    private static final Pattern EMBEDDED_CREDENTIALS = Pattern.compile(
            "(?i)(?:[?&;(]\\s*(?:user(?:name)?|[a-z]*password|passwd|pwd)\\s*=|//[^/?;]+@|jdbc:oracle:thin:[^@]+@)");

    public String validationError() {
        if (!type.accepts(url)) {
            return "Enter a JDBC URL for " + type + ". For example, " + type.getExampleUrl();
        }
        if (EMBEDDED_CREDENTIALS.matcher(url).find()) {
            return "Enter credentials in the authentication fields.";
        }
        if ((authentication == AuthenticationMode.USER || authentication == AuthenticationMode.USER_PASSWORD)
                && username.isBlank()) {
            return "Enter a database username.";
        }
        return null;
    }

    public Connection open(String password) throws SQLException {
        String error = validationError();
        if (error != null) {
            throw new IllegalArgumentException(error);
        }
        if (authentication == AuthenticationMode.USER_PASSWORD && (password == null || password.isEmpty())) {
            throw new IllegalArgumentException("Enter a database password in Settings | Tools | NullNotion.");
        }
        try {
            Class.forName(type.getDriver());
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException("JDBC driver unavailable for " + type, ex);
        }
        Properties properties = new Properties();
        switch (type) {
            case PostgreSQL -> {
                properties.setProperty("connectTimeout", "10");
                properties.setProperty("socketTimeout", "20");
            }
            case MySQL -> {
                properties.setProperty("connectTimeout", "10000");
                properties.setProperty("socketTimeout", "20000");
            }
            case MSSQL -> {
                properties.setProperty("loginTimeout", "10");
                properties.setProperty("socketTimeout", "20000");
            }
            case Oracle -> {
                properties.setProperty("oracle.net.CONNECT_TIMEOUT", "10000");
                properties.setProperty("oracle.jdbc.ReadTimeout", "20000");
            }
        }
        if (authentication == AuthenticationMode.USER || authentication == AuthenticationMode.USER_PASSWORD) {
            properties.setProperty("user", username);
            properties.setProperty("password", authentication == AuthenticationMode.USER_PASSWORD ? password : "");
        }
        return DriverManager.getConnection(url, properties);
    }
}
