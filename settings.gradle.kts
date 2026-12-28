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
        google()
        mavenCentral()
    }
}
rootProject.name = "knowly-android"
include(":app")
include(":core:model")
include(":core:contracts")
include(":core:domain")
include(":core:designsystem")
include(":core:navigation")
include(":data:library")
include(":feature:home")
include(":core:identity")
include(":core:sync")
include(":feature:reader")
include(":feature:create")
include(":feature:study-systems")
include(":feature:social")
include(":feature:notebooks")
include(":feature:print")
include(":benchmark")
