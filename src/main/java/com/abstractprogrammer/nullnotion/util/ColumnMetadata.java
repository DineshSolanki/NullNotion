package com.abstractprogrammer.nullnotion.util;

import com.intellij.openapi.progress.ProgressIndicator;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

final class ColumnMetadata {
    record TableIdentity(String catalog, String schema, String name) {
        String displayName() {
            return java.util.stream.Stream.of(catalog, schema, name)
                    .filter(part -> part != null && !part.isEmpty())
                    .collect(java.util.stream.Collectors.joining("."));
        }
    }

    record TableColumns(TableIdentity identity, Map<String, Boolean> columns) {}

    static final class AmbiguousTableException extends SQLException {}

    private ColumnMetadata() {}

    static TableColumns inspect(Connection connection, EntityMapping.Table table, ProgressIndicator indicator)
            throws SQLException {
        DatabaseMetaData metadata = connection.getMetaData();
        String catalog = table.catalog().isEmpty() ? emptyToNull(connection.getCatalog()) : identifier(metadata, table.catalog());
        String schema = table.schema().isEmpty() ? emptyToNull(DatabaseHelper.currentSchema(connection)) : identifier(metadata, table.schema());
        String name = identifier(metadata, table.name());
        String escape = metadata.getSearchStringEscape();
        Map<String, Boolean> nullability = new HashMap<>();
        TableIdentity identity = null;
        try (ResultSet columns = metadata.getColumns(catalog, pattern(schema, escape), pattern(name, escape), null)) {
            while (columns.next()) {
                indicator.checkCanceled();
                TableIdentity candidate = new TableIdentity(columns.getString("TABLE_CAT"), columns.getString("TABLE_SCHEM"),
                        columns.getString("TABLE_NAME"));
                if (!name.equals(candidate.name()) || (schema != null && !schema.equals(candidate.schema()))
                        || (catalog != null && !catalog.equals(candidate.catalog()))) {
                    continue;
                }
                if (identity != null && !Objects.equals(identity, candidate)) {
                    throw new AmbiguousTableException();
                }
                identity = candidate;
                int nullable = columns.getInt("NULLABLE");
                if (!columns.wasNull() && (nullable == DatabaseMetaData.columnNullable || nullable == DatabaseMetaData.columnNoNulls)) {
                    nullability.put(columns.getString("COLUMN_NAME"), nullable == DatabaseMetaData.columnNullable);
                } else {
                    nullability.put(columns.getString("COLUMN_NAME"), null);
                }
            }
        }
        return new TableColumns(identity, nullability);
    }

    static String identifier(DatabaseMetaData metadata, String name) throws SQLException {
        if (name.length() > 1 && ((name.startsWith("\"") && name.endsWith("\""))
                || (name.startsWith("`") && name.endsWith("`")) || (name.startsWith("[") && name.endsWith("]")))) {
            return name.substring(1, name.length() - 1);
        }
        if (metadata.storesUpperCaseIdentifiers()) {
            return name.toUpperCase(Locale.ROOT);
        }
        return metadata.storesLowerCaseIdentifiers() ? name.toLowerCase(Locale.ROOT) : name;
    }

    private static String pattern(String identifier, String escape) {
        if (identifier == null || escape == null || escape.isEmpty()) {
            return identifier;
        }
        return identifier.replace(escape, escape + escape).replace("_", escape + "_").replace("%", escape + "%");
    }

    private static String emptyToNull(String identifier) {
        return identifier == null || identifier.isEmpty() ? null : identifier;
    }
}
