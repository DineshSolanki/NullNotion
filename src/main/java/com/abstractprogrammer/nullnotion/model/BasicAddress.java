package com.abstractprogrammer.nullnotion.model;

import com.abstractprogrammer.nullnotion.enums.DatabaseType;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record BasicAddress(String host, String port, String database) {
    private static final String HOST = "(?:[\\p{L}\\p{N}_.-]+|\\[[0-9A-Fa-f:.]+])";
    private static final String DATABASE = "[\\p{L}\\p{N}_.-]+";
    private static final String ADDRESS = "(%s):([0-9]{1,5})".formatted(HOST);

    public static BasicAddress defaults(DatabaseType type, String database) {
        String port = switch (type) {
            case MSSQL -> "1433";
            case MySQL -> "3306";
            case PostgreSQL -> "5432";
            case Oracle -> "1521";
        };
        return new BasicAddress("localhost", port, database);
    }

    public static BasicAddress parse(DatabaseType type, String url) {
        String prefix = switch (type) {
            case MSSQL -> "jdbc:sqlserver://";
            case MySQL -> "jdbc:mysql://";
            case PostgreSQL -> "jdbc:postgresql://";
            case Oracle -> "jdbc:oracle:thin:@//";
        };
        String separator = type == DatabaseType.MSSQL ? ";databaseName=" : "/";
        Matcher match = Pattern.compile(Pattern.quote(prefix) + ADDRESS + Pattern.quote(separator)
                + "(" + DATABASE + ")").matcher(url);
        if (!match.matches()) {
            return null;
        }
        BasicAddress address = new BasicAddress(match.group(1), match.group(2), match.group(3));
        return address.validationError() == null ? address : null;
    }

    public String validationError() {
        if (!host.matches(HOST)) {
            return "Enter a hostname, IPv4 address, or bracketed IPv6 address.";
        }
        if (!port.matches("[0-9]{1,5}") || Integer.parseInt(port) < 1 || Integer.parseInt(port) > 65535) {
            return "Enter a port from 1 to 65535.";
        }
        if (database.isEmpty()) {
            return "Enter the database or service name.";
        }
        if (!database.matches(DATABASE)) {
            return "Use a JDBC URL for database or service names with special characters.";
        }
        return null;
    }

    public String url(DatabaseType type) {
        return switch (type) {
            case MSSQL -> "jdbc:sqlserver://%s:%s;databaseName=%s".formatted(host, port, database);
            case MySQL -> "jdbc:mysql://%s:%s/%s".formatted(host, port, database);
            case PostgreSQL -> "jdbc:postgresql://%s:%s/%s".formatted(host, port, database);
            case Oracle -> "jdbc:oracle:thin:@//%s:%s/%s".formatted(host, port, database);
        };
    }

    public String displayName() {
        return host + ":" + port + " / " + database;
    }
}
