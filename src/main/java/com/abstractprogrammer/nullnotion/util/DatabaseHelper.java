package com.abstractprogrammer.nullnotion.util;

import javax.net.ssl.SSLException;
import java.net.SocketTimeoutException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.SQLTimeoutException;

public final class DatabaseHelper {
    private DatabaseHelper() {}

    public static String currentSchema(Connection connection) throws SQLException {
        try {
            return connection.getSchema();
        } catch (SQLFeatureNotSupportedException ignored) {
            return null;
        }
    }

    public static String describeFailure(Exception exception) {
        if (exception instanceof IllegalArgumentException || exception instanceof IllegalStateException) {
            return exception.getMessage();
        }
        if (exception instanceof SQLException sql) {
            for (Throwable cause = sql; cause != null; cause = cause.getCause()) {
                if (cause instanceof SSLException) {
                    return "TLS negotiation failed. Check the server certificate and the driver's TLS settings.";
                }
                if (cause instanceof SQLTimeoutException || cause instanceof SocketTimeoutException) {
                    return "The database request timed out. Check the host, port, and network access.";
                }
            }
            String state = sql.getSQLState();
            if (state != null && state.startsWith("28")) {
                return "Database authentication failed. Check the username and password in NullNotion settings.";
            }
            if (state != null && state.startsWith("08")) {
                return "Could not reach the database. Check the host, port, and network access.";
            }
            if ("42501".equals(state)) {
                return "The database user does not have permission for this request.";
            }
            if (state != null && state.matches("[A-Z0-9]{5}")) {
                return "Database connection failed (SQL state " + state + "). Check the JDBC URL and permissions.";
            }
        }
        return "Database connection failed. Check the JDBC URL and connection settings.";
    }
}
