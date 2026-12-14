import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "com.abstractprogrammer"
version = "1.4.1"

val minimumIde = "2025.3.6.2"
val currentIde = "2026.3"
val localIdePath = providers.gradleProperty("localIdePath")
val verificationIdePath = providers.gradleProperty("verificationIdePath").orElse(localIdePath)

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        if (localIdePath.isPresent) {
            local(localIdePath.get())
        } else {
            intellijIdea(minimumIde)
        }
        bundledPlugin("com.intellij.java")
        testFramework(TestFrameworkType.Platform)
        testFramework(TestFrameworkType.Plugin.Java)
        pluginVerifier()
        zipSigner()
    }

    implementation("com.microsoft.sqlserver:mssql-jdbc:13.6.3.jre11")
    implementation("com.mysql:mysql-connector-j:9.7.0")
    implementation("org.postgresql:postgresql:42.7.15")
    implementation("com.oracle.database.jdbc:ojdbc11:23.26.4.0.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.h2database:h2:2.2.224")
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
}

tasks.verifyPlugin {
    // The target IDE distributions already contain all IntelliJ plugin dependencies.
    offline.set(true)
}

intellijPlatform {
    instrumentCode.set(false)
    pluginConfiguration {
        ideaVersion {
            sinceBuild.set("253.33813.99")
            untilBuild.set("263.*")
        }
    }
    pluginVerification {
        ides {
            create(IntelliJPlatformType.IntellijIdea, minimumIde)
            if (verificationIdePath.isPresent) {
                local(file(verificationIdePath.get()))
            } else {
                create(IntelliJPlatformType.IntellijIdea, currentIde)
            }
        }
    }
    signing {
        val certificate = providers.environmentVariable("CERTIFICATE_CHAIN")
        val key = providers.environmentVariable("PRIVATE_KEY")
        if (certificate.isPresent) certificateChainFile.set(file(certificate.get()))
        if (key.isPresent) privateKeyFile.set(file(key.get()))
        password.set(providers.environmentVariable("PRIVATE_KEY_PASSWORD"))
    }
    publishing {
        token.set(providers.environmentVariable("PUBLISH_TOKEN"))
    }
}
