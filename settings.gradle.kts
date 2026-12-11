pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // Variante B (ohne GitHub-Token): karoo-ext lokal mit `./gradlew lib:publishToMavenLocal` bauen
        mavenLocal()
        google()
        mavenCentral()
        // Variante A: karoo-ext von GitHub Packages (braucht Token mit Scope read:packages)
        maven {
            url = uri("https://maven.pkg.github.com/hammerheadnav/karoo-ext")
            credentials {
                username = providers.gradleProperty("gpr.user").orElse(providers.environmentVariable("GPR_USER")).orNull
                password = providers.gradleProperty("gpr.key").orElse(providers.environmentVariable("GPR_KEY")).orNull
            }
        }
    }
}

rootProject.name = "FuelBuddy"
include(":app")
