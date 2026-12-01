plugins {
    id("java")
    id("org.jetbrains.intellij.platform") version "2.10.2"
}

group = "com.pixeldweller"
version = "0.1-alpha"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

// -PlocalIdePath=/path/to/idea (or gradle.properties) uses an installed IDE instead of downloading one
val localIdePath: String? = providers.gradleProperty("localIdePath").orNull

dependencies {
    intellijPlatform {
        if (localIdePath != null) local(localIdePath) else intellijIdea("2025.3.4")
        bundledPlugin("com.intellij.java")
    }
}

intellijPlatform {
    // the matching java-compiler-ant-tasks for a local IDE build is usually not cached (offline)
    instrumentCode = localIdePath == null

    pluginConfiguration {
        ideaVersion {
            sinceBuild = "252.25557"
        }

        changeNotes = """
            0.1-alpha: Initial release — scans Spring Boot controllers and checks whether the
            Vue.js frontend consumes them (service naming, endpoint calls, DTO/model contracts).
        """.trimIndent()
    }
}

tasks {
    withType<JavaCompile> {
        sourceCompatibility = "21"
        targetCompatibility = "21"
        options.encoding = "UTF-8"
        options.compilerArgs.add("-Xlint:deprecation")
    }
}
