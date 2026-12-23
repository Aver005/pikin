pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "pikin-android"
// Галерея отдельно от оболочки: ту же библиотеку можно встроить в другое приложение.
include(":app", ":pikin")
