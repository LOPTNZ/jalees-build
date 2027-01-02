import java.net.URI
import java.util.Properties

plugins {
    id("com.android.application") version "8.13.2"
    kotlin("android") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
}

// always the same key (../signing), so a new version installs over the old one and his data stays
val sign = Properties().apply { file("../signing/jalees.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
val key = sign.getProperty("storeFile")?.let { file("../signing/$it") }?.takeIf { it.exists() }

android {
    namespace = "com.abdullah.jalees"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.abdullah.jalees"; minSdk = 26; targetSdk = 36
        versionCode = (System.getenv("JALEES_BUILD") ?: "1").toInt() + 1000
        versionName = System.getenv("JALEES_VERSION") ?: "2.8.0"
    }
    signingConfigs { if (key != null) create("jalees") { storeFile = key; storePassword = sign.getProperty("storePassword"); keyAlias = sign.getProperty("keyAlias") ?: "jalees"; keyPassword = sign.getProperty("storePassword") } }
    flavorDimensions += "edition"
    productFlavors {
        create("clean") { dimension = "edition"; buildConfigField("boolean", "DEMO", "false"); resValue("string", "app_name", "جليس") }
        create("demo") { dimension = "edition"; applicationIdSuffix = ".demo"; buildConfigField("boolean", "DEMO", "true"); resValue("string", "app_name", "جليس تجريبي") }
    }
    buildTypes { release { isMinifyEnabled = true; isShrinkResources = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "keep.pro"); signingConfig = signingConfigs.findByName("jalees") ?: signingConfigs.getByName("debug") } }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    sourceSets["main"].apply { kotlin.srcDir("../shared"); res.srcDir(layout.buildDirectory.dir("jalees/res")); assets.srcDir(layout.buildDirectory.dir("jalees/assets")) }
    androidResources { noCompress += listOf("traineddata", "m4a") }
    defaultConfig { ndk { abiFilters += ((project.findProperty("abis") as String?) ?: "arm64-v8a,armeabi-v7a,x86_64").split(",") } }
    packaging { jniLibs.useLegacyPackaging = true; resources.excludes += listOf("/META-INF/{AL2.0,LGPL2.1}") }
    lint { checkReleaseBuilds = false; abortOnError = true; checkOnly += listOf("NewApi", "MissingPermission", "MissingForegroundServiceType", "ForegroundServicePermission"); textReport = true }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

// what both phones share: the fonts, the English words, the sample library, and the reading page with everything it reads by
val fonts = tasks.register<Copy>("jaleesFonts") { from("../../Wird/Fonts") { include("*.ttf") }; rename { it.lowercase().replace('-', '_') }; into(layout.buildDirectory.dir("jalees/res/font")) }
// the sounds behind a session, found by their names
val sounds = tasks.register<Copy>("jaleesSounds") { from("../../Wird/Sounds") { include("*.m4a") }; into(layout.buildDirectory.dir("jalees/res/raw")) }
// the words of a photographed page: Tesseract's small models (Apache licence), kept with the build's own downloads
val words = tasks.register("jaleesWords") { val to = layout.buildDirectory.dir("jalees/assets/tessdata"); outputs.dir(to); doLast { for (l in listOf("ara", "eng")) { val f = to.get().file("$l.traineddata").asFile; if (f.length() < 100_000) { f.parentFile.mkdirs(); URI("https://github.com/tesseract-ocr/tessdata_fast/raw/main/$l.traineddata").toURL().openStream().use { i -> f.outputStream().use { i.copyTo(it) } } } } } }
val things = tasks.register<Copy>("jaleesAssets") { from("../../Shared/en.json"); from("../../Wird/App/Seed") { into("seed") }; from("../../Wird/www") { into("www"); filesMatching("reader/reader.html") { filter { it.replace("<script src=\"speech.js\">", "<script src=\"android.js\"></script><script src=\"speech.js\">") } } }; from("../page") { into("www/reader") }; from("../../Wird/EpubFonts") { into("www/fonts") }; into(layout.buildDirectory.dir("jalees/assets")) }
tasks.named("preBuild") { dependsOn(fonts, things, sounds, words) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.01.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.camera:camera-camera2:1.5.2")
    implementation("androidx.camera:camera-lifecycle:1.5.2")
    implementation("androidx.camera:camera-view:1.5.2")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
