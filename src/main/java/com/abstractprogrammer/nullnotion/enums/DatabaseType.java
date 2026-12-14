package com.abstractprogrammer.nullnotion.enums;

public enum DatabaseType {
    MSSQL("com.microsoft.sqlserver.jdbc.SQLServerDriver", "jdbc:sqlserver:",
            "jdbc:sqlserver://localhost:1433;databaseName=mydb", "jdbc:sqlserver://%s:%s;database=%s"),
    MySQL("com.mysql.cj.jdbc.Driver", "jdbc:mysql:",
            "jdbc:mysql://localhost:3306/mydb", "jdbc:mysql://%s:%s/%s"),
    PostgreSQL("org.postgresql.Driver", "jdbc:postgresql:",
            "jdbc:postgresql://localhost:5432/mydb", "jdbc:postgresql://%s:%s/%s"),
    Oracle("oracle.jdbc.OracleDriver", "jdbc:oracle:",
            "jdbc:oracle:thin:@//localhost:1521/myservice", "jdbc:oracle:thin:@%s:%s:%s");

    private final String driver;
    private final String urlPrefix;
    private final String exampleUrl;
    private final String legacyFormat;

    DatabaseType(String driver, String urlPrefix, String exampleUrl, String legacyFormat) {
        this.driver = driver;
        this.urlPrefix = urlPrefix;
        this.exampleUrl = exampleUrl;
        this.legacyFormat = legacyFormat;
    }

    public String getDriver() {
        return driver;
    }

    public boolean accepts(String url) {
        return url.startsWith(urlPrefix) && url.length() > urlPrefix.length();
    }

    public String getExampleUrl() {
        return exampleUrl;
    }

    public String legacyUrl(String host, String port, String database) {
        return legacyFormat.formatted(host, port, database);
    }
}
