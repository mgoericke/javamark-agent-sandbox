import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "de.javamark"
// The version comes from the release tag: the release workflow passes -PpluginVersion=<version>.
// Local builds use `git describe` (e.g. 0.8.0, or 0.8.0-3-gabc1234 three commits after it).
version = providers.gradleProperty("pluginVersion").orElse(
    providers.exec {
        commandLine("git", "describe", "--tags", "--match", "plugin-v*")
        isIgnoreExitValue = true
    }.standardOutput.asText.map { it.trim().removePrefix("plugin-v").ifEmpty { "0.0.0-dev" } }
).get()

// GitHub Actions passes secrets that are not set as empty strings.
fun secret(name: String): Provider<String> = providers.environmentVariable(name).filter { it.isNotBlank() }

repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        // No generated overrides of IDE interface defaults: the Plugin Verifier reports them as deprecated API calls.
        jvmDefault.set(JvmDefaultMode.NO_COMPATIBILITY)
        // 2025.3 ships an older Kotlin stdlib than 2026.3: stay on its API.
        apiVersion.set(KotlinVersion.KOTLIN_2_2)
    }
}

dependencies {
    intellijPlatform {
        val localIde = providers.gradleProperty("localIdePath").orNull
        if (!localIde.isNullOrBlank() && file(localIde).exists()) local(localIde) else intellijIdea("2025.3")
        bundledPlugin("org.jetbrains.plugins.terminal")
        // JSON schema support for the YAML editor (optional dependency, see json-schema.xml).
        bundledPlugin("com.intellij.modules.json")
    }
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // The 2025.3 platform test runtime loads JUnit 4 classes.
    testRuntimeOnly("junit:junit:4.13.2")
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "253"
            untilBuild = "263.*"
        }
        // project.version: a plain "version" is the pluginConfiguration property here.
        changeNotes = "<p><a href=\"https://github.com/mgoericke/javamark-agent-sandbox/releases/tag/plugin-v${project.version}\">" +
            "Release notes for ${project.version}</a></p>"
    }
    // The checks JetBrains Marketplace runs on every upload: ./gradlew verifyPlugin -PlocalIdePath=
    pluginVerification {
        ides { recommended() }
    }
    // Used by the "marketplace" job in .github/workflows/release.yml. Without a key the upload is unsigned.
    signing {
        certificateChain = secret("CERTIFICATE_CHAIN")
        privateKey = secret("PRIVATE_KEY")
        password = secret("PRIVATE_KEY_PASSWORD")
    }
    publishing {
        token = secret("PUBLISH_TOKEN")
        channels = providers.gradleProperty("marketplaceChannel").orElse("default").map { listOf(it) }
    }
    buildSearchableOptions = false
}

tasks.test {
    useJUnitPlatform()
}

// End-to-end helper: the filtered endpoint without an IDE around it.
val devRuntime: Configuration by configurations.creating
dependencies {
    devRuntime("org.jetbrains.kotlin:kotlin-stdlib:2.4.21")
    devRuntime("com.google.code.gson:gson:2.13.2")
}
tasks.register<JavaExec>("devMcpServer") {
    group = "verification"
    classpath = sourceSets["main"].output + sourceSets["test"].output + devRuntime
    mainClass.set("de.javamark.agentsandbox.mcp.DevMcpServerKt")
    args(
        providers.gradleProperty("port").getOrElse("64481"),
        providers.gradleProperty("token").getOrElse(""),
    )
}

// ./gradlew runIde -PopenProject=/path opens that project in the sandbox IDE (screenshots, manual tests).
tasks.named<org.jetbrains.intellij.platform.gradle.tasks.RunIdeTask>("runIde") {
    providers.gradleProperty("openProject").orNull?.let { args(it) }
}

// Both UIs use the same reviewed advisory data; no network access at runtime.
tasks.processResources {
    from("../web-ui/src/backend/sbx-advisories.json")
}
