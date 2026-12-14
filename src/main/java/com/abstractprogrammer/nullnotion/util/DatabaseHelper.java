package com.abstractprogrammer.nullnotion.util;

import java.sql.SQLException;

public final class DatabaseHelper {
    private DatabaseHelper() {}

    public static String describeFailure(Exception exception) {
        if (exception instanceof IllegalArgumentException || exception instanceof IllegalStateException) {
            return exception.getMessage();
        }
        if (exception instanceof SQLException sql) {
            String state = sql.getSQLState();
            if (state != null && state.startsWith("28")) {
                return "Database authentication failed. Check the username and password in NullNotion settings.";
            }
            if (state != null && state.matches("[A-Z0-9]{5}")) {
                return "Database connection failed (SQL state " + state + "). Check the JDBC URL and permissions.";
            }
        }
        return "Database connection failed. Check the JDBC URL and connection settings.";
    }
}
