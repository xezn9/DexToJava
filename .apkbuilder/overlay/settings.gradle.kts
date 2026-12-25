pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // مرآة Google لـ Maven Central، لأن الأصلي أحياناً يرفض سيرفرات البناء (429)
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}
rootProject.name = "Glasmio"
include(":glasmio-core", ":glasmio-glass", ":glasmio-icons", ":glasmio-ui", ":glasmio-scaffold", ":glasmio-preference")
include(":app")
