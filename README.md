# NullNotion

NullNotion is an IntelliJ IDEA plugin that reads your database schema and applies matching nullability annotations to Java JPA entity fields.

[Project website and interactive demo](https://dineshsolanki.github.io/NullNotion/) · [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/20902-nullnotion) · [GitHub releases](https://github.com/DineshSolanki/NullNotion/releases)

[![NullNotion website preview showing database constraints beside the annotated Java entity](https://dineshsolanki.github.io/NullNotion/social-preview.jpg)](https://dineshsolanki.github.io/NullNotion/#example)

## What’s in 1.4

- **Batch processing.** Select multiple Java entity files and annotate them using one database connection. The notification shows how many files were checked and how many annotations were added.
- **Jakarta and legacy JPA.** Works with `jakarta.persistence` and `javax.persistence` entities.
- **Annotation library choice.** Use JetBrains, JSpecify, or Spring annotations already on your project’s classpath.
- **Project-level setup.** Test the JDBC connection in Settings and save the database password in IntelliJ Password Safe.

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

Open **Settings → Plugins → Marketplace** and search for **NullNotion**. To install a downloaded or locally built ZIP, use **Settings → Plugins → ⚙ → Install Plugin from Disk**. This README describes 1.4. The Marketplace and GitHub releases show which versions are publicly available.

## Set up and run

1. Open **Settings → Tools → NullNotion** in the project you want to annotate.
2. Select PostgreSQL, MySQL, SQL Server, or Oracle. Enter the JDBC URL and choose the authentication method. Use the username and password fields for credentials. NullNotion stores passwords in IntelliJ Password Safe.
3. Choose the annotation library already on the project’s classpath. NullNotion supports JetBrains `@Nullable` and `@NotNull`, plus JSpecify and Spring `@Nullable` and `@NonNull`.
4. Click **Test Connection**, then **Apply** or **OK**.
5. Select one or more entity files in the Project tool window and choose **Apply Database Nullability** from the context menu. You can also run it from the editor context menu for one file.

The action reads database metadata and edits Java source. The completion notification counts checked files and added annotations. Use IntelliJ’s **Undo** to roll back edits per file.

## Mapping rules

- NullNotion uses `@Table` when supplied and falls back to the entity name or Java class name. It uses the connection’s current catalog and schema unless the entity maps to a specific catalog or schema.
- It checks fields with `@Column` and fields with an explicitly named `@JoinColumn` on the primary table. An unnamed `@Column` uses the Java field name. For projects with a custom naming strategy, supply the database names explicitly.
- It preserves existing field nullability, skips Java primitives, and applies annotations only when the database reports known nullability and the library resolves in the project.
- The connection must be able to read column metadata for the relevant tables. A read-only database account is sufficient.

**Upgrading from 1.3:** Existing project JDBC URLs and database types are retained. Check the authentication mode and re-enter the password once to save it in Password Safe. Version 1.3 could store credentials in application settings XML. If that file or a credential-bearing JDBC URL was shared, rotate the exposed credential.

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
