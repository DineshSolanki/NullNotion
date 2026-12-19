# NullNotion

NullNotion is an IntelliJ IDEA plugin that reads your database schema and applies matching nullability annotations to Java JPA entity fields.

[Project website and interactive demo](https://dineshsolanki.github.io/NullNotion/) · [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/20902-nullnotion) · [GitHub releases](https://github.com/DineshSolanki/NullNotion/releases)

[![NullNotion website preview showing database constraints beside the annotated Java entity](https://dineshsolanki.github.io/NullNotion/social-preview.jpg)](https://dineshsolanki.github.io/NullNotion/#example)

## Features

- **Reviewable batch edits.** Scan multiple Java entity files over one connection. Review the IntelliJ diff and skip reasons, then apply the files you select. One Undo reverts the applied batch.
- **Jakarta and legacy JPA.** Works with `jakarta.persistence` and `javax.persistence` entities.
- **Annotation library choice.** Use JetBrains, JSpecify, or Spring annotations already on your project’s classpath.
- **Project-level setup.** Enter a host, port, and database or use an advanced JDBC URL. Download the selected driver in Settings and store the username and password in IntelliJ Password Safe.

| Supported databases | IntelliJ IDEA for 1.4 |
| --- | --- |
| PostgreSQL, MySQL, SQL Server, Oracle | 2025.3.6.2 through 2026.3 |

For example, if the database declares `email` as `NOT NULL` and allows `display_name` to be null, NullNotion adds these JetBrains annotations.

```java
@Entity
@Table(name = "customer")
class Customer {
    @Column
    @NotNull
    private String email;

    @Column(name = "display_name")
    @Nullable
    private String displayName;
}
```

## Install

Open **Settings → Plugins → Marketplace** and search for **NullNotion**. To install a downloaded or locally built ZIP, use **Settings → Plugins → ⚙ → Install Plugin from Disk**. The workflow below applies to NullNotion 1.5.0.

## Set up and run

1. Open **Settings → Tools → NullNotion** in the project you want to annotate.
2. Select PostgreSQL, MySQL, SQL Server, or Oracle. Fill in the host, port, and database or service name. Select **Use JDBC URL** for custom driver options, such as TLS or driver-managed authentication. Enter credentials in the authentication fields. NullNotion stores usernames and passwords in IntelliJ Password Safe.
3. Click **Download Driver** the first time you use a database type. NullNotion downloads the selected JDBC driver and its dependencies from Maven Central and caches them for reuse. Click **Test Connection** and check the inline result.
4. Under **Annotations**, choose JetBrains, JSpecify, or Spring and check which project modules have the library. Click **Apply** or **OK**.
5. Select one or more Java entity files and run **Preview Nullability Changes** from the Project or editor context menu, or from **Find Action**.
6. Verify the database and schema, review proposed source changes and skip reasons, then click **Apply Selected**. IntelliJ’s **Undo** reverts the batch together.

## Mapping rules

- NullNotion uses `@Table` when supplied and falls back to the entity name or Java class name. It uses the connection’s current catalog and schema unless the entity maps to a specific catalog or schema.
- It checks fields with `@Column` and explicitly named `@JoinColumn` mappings on the primary table. **Implicit names** can convert names such as `CustomerAccount` and `displayName` to `customer_account` and `display_name`. Explicit database names retain their mappings.
- It preserves existing field annotations and skips secondary-table mappings, generated IDs, and primitives. It applies annotations only when the database reports known nullability and the library resolves in the field’s module.
- The connection must be able to read column metadata for the relevant tables. A read-only database account is sufficient.

**Upgrading an existing project.** NullNotion moves saved usernames into Password Safe when it loads the connection. Passwords already saved by NullNotion migrate with the username. Install the selected driver once after upgrading from a version that bundled drivers.

**Upgrading from 1.3.** Existing project JDBC URLs and database types are retained. Check the authentication mode and re-enter the password once to save it in Password Safe. Version 1.3 could store credentials in application settings XML. If that file or a credential-bearing JDBC URL was shared, rotate the exposed credential.

## Build and verify

Use JDK 21 and the Gradle wrapper. On Windows use `gradlew.bat` in place of `sh ./gradlew`.

```sh
sh ./gradlew test buildPlugin verifyPluginStructure
sh ./gradlew verifyPlugin
```

The installable ZIP is in `build/distributions`. Run `sh ./gradlew runIde` to open a separate test IDE. To use a local IDE installation, pass `-PlocalIdePath=/path/to/idea` and run Gradle with the JDK required by that IDE.

## Marketplace releases

GitHub Actions tests and packages the plugin for pull requests and pushes to `master`. To release a new version, update the version in `build.gradle.kts` and push its matching `vX.Y.Z` tag on `master`. The tag workflow checks IDE compatibility and uploads the verified ZIP with the repository’s `PUBLISH_TOKEN` secret. JetBrains reviews the update before making it available.

For a bug report, include your IntelliJ IDEA and plugin versions, database type, and an example entity with sensitive values removed. [Open an issue](https://github.com/DineshSolanki/NullNotion/issues)

NullNotion is licensed under [GPL-3.0](https://www.gnu.org/licenses/gpl-3.0.html).
