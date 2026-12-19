package com.abstractprogrammer.nullnotion.service;

import com.abstractprogrammer.nullnotion.enums.DatabaseType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.progress.ProgressIndicator;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Driver;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

@Service
public final class JdbcDrivers {
    private static final String MAVEN_CENTRAL = "https://repo.maven.apache.org/maven2/";
    private static final long MAX_ARTIFACT_BYTES = 32L * 1024 * 1024;
    private final Path directory = Path.of(PathManager.getSystemPath(), "nullnotion", "jdbc");
    private final Map<DatabaseType, Driver> drivers = new EnumMap<>(DatabaseType.class);

    public static JdbcDrivers getInstance() {
        return ApplicationManager.getApplication().getService(JdbcDrivers.class);
    }

    private record Artifact(String path, String sha256) {
        String filename() {
            return path.substring(path.lastIndexOf('/') + 1);
        }
    }

    private static List<Artifact> artifacts(DatabaseType type) {
        return switch (type) {
            case MSSQL -> List.of(new Artifact("com/microsoft/sqlserver/mssql-jdbc/13.6.3.jre11/mssql-jdbc-13.6.3.jre11.jar",
                    "68d62bf746aebd53379d85d98dcf52f71c1ea959341f3e649bd15eedd43964a6"));
            case MySQL -> List.of(new Artifact("com/mysql/mysql-connector-j/9.7.0/mysql-connector-j-9.7.0.jar",
                            "0353648eaa1c91e0f4020c959abf756bc866ffd583df22ae6b6f6e0cbd43eb44"),
                    new Artifact("com/google/protobuf/protobuf-java/4.31.1/protobuf-java-4.31.1.jar",
                            "d60dfe7c68a0d38a248cca96924f289dc7e1966a887ee7cae397701af08575ae"));
            case PostgreSQL -> List.of(new Artifact("org/postgresql/postgresql/42.7.15/postgresql-42.7.15.jar",
                            "9776fca62dfc84f312d5c1aff9791f6f3cf56d518a8eca4a3a8dca7a95ef8881"),
                    new Artifact("org/checkerframework/checker-qual/3.55.1/checker-qual-3.55.1.jar",
                            "857658c8bdcbff794949a8d9922f88d63ee3751c203c7cd7d21ea97f9e745288"));
            case Oracle -> List.of(new Artifact("com/oracle/database/jdbc/ojdbc11/23.26.4.0.0/ojdbc11-23.26.4.0.0.jar",
                    "df977e9291499cd4ceee7d577462c285987dd2ad0216637c0865eb98956a9e6e"));
        };
    }

    public synchronized void install(DatabaseType type, ProgressIndicator indicator) throws IOException {
        Files.createDirectories(directory);
        for (Artifact artifact : artifacts(type)) {
            indicator.checkCanceled();
            Path target = directory.resolve(artifact.filename());
            if (verified(target, artifact)) {
                continue;
            }
            indicator.setText2(artifact.filename());
            download(artifact, target, indicator);
        }
    }

    public synchronized Driver driver(DatabaseType type) {
        Driver existing = drivers.get(type);
        if (existing != null) {
            return existing;
        }
        String missing = "Download the " + type + " JDBC driver in Settings | Tools | NullNotion.";
        try {
            List<Artifact> artifacts = artifacts(type);
            URL[] urls = new URL[artifacts.size()];
            for (int index = 0; index < artifacts.size(); index++) {
                Artifact artifact = artifacts.get(index);
                Path path = directory.resolve(artifact.filename());
                if (!verified(path, artifact)) {
                    throw new IllegalStateException(missing);
                }
                urls[index] = path.toUri().toURL();
            }
            // Keep an isolated loader for each driver so vendors can use different library versions.
            URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
            try {
                Driver driver = Class.forName(type.getDriver(), true, loader).asSubclass(Driver.class)
                        .getDeclaredConstructor().newInstance();
                drivers.put(type, driver);
                return driver;
            } catch (ReflectiveOperationException | LinkageError ex) {
                loader.close();
                throw new IllegalStateException("Could not load the " + type + " JDBC driver.", ex);
            }
        } catch (IOException ex) {
            throw new IllegalStateException(missing, ex);
        }
    }

    private static void download(Artifact artifact, Path target, ProgressIndicator indicator) throws IOException {
        Path temporary = Files.createTempFile(target.getParent(), "driver-", ".tmp");
        try {
            HttpURLConnection connection = (HttpURLConnection) URI.create(MAVEN_CENTRAL + artifact.path()).toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(10_000);
            try {
                if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                    throw new IOException("Maven Central returned HTTP " + connection.getResponseCode() + ".");
                }
                try (InputStream input = connection.getInputStream(); var output = Files.newOutputStream(temporary)) {
                    byte[] buffer = new byte[64 * 1024];
                    long received = 0;
                    for (int count; (count = input.read(buffer)) != -1; ) {
                        indicator.checkCanceled();
                        received += count;
                        if (received > MAX_ARTIFACT_BYTES) {
                            throw new IOException("The driver download exceeded the size limit.");
                        }
                        output.write(buffer, 0, count);
                    }
                }
            } finally {
                connection.disconnect();
            }
            indicator.checkCanceled();
            if (!verified(temporary, artifact)) {
                throw new IOException("The downloaded driver did not match its expected checksum.");
            }
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static boolean verified(Path path, Artifact artifact) throws IOException {
        if (!Files.isRegularFile(path) || Files.size(path) > MAX_ARTIFACT_BYTES) {
            return false;
        }
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        try (DigestInputStream input = new DigestInputStream(Files.newInputStream(path), digest)) {
            input.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest()).equals(artifact.sha256());
    }
}
