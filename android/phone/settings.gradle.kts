// Jalees for Android, the native app: its own code here (what the phone does), everything else from ../shared.
pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral(); maven("https://jitpack.io") { content { includeGroup("cz.adaptech.tesseract4android") } } } }
rootProject.name = "jalees-phone"
