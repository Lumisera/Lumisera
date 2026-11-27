import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.Copy
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val signingProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use(::load)
}

android {
    namespace = "com.lumisera.downloader"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lumisera.downloader"
        minSdk = 29
        targetSdk = 35
        versionCode = 19990909
        versionName = "9.9.1999 Lumisera"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    signingConfigs {
        create("release") {
            val storePath = signingProperties.getProperty("lumisera.storeFile")
                ?: error("Missing lumisera.storeFile in local.properties; run scripts/setup_codespace.sh")
            storeFile = file(storePath)
            storePassword = signingProperties.getProperty("lumisera.storePassword")
                ?: error("Missing lumisera.storePassword in local.properties")
            keyAlias = signingProperties.getProperty("lumisera.keyAlias")
                ?: error("Missing lumisera.keyAlias in local.properties")
            keyPassword = signingProperties.getProperty("lumisera.keyPassword")
                ?: error("Missing lumisera.keyPassword in local.properties")
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.compose.material:material-icons-extended")
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("net.java.dev.jna:jna:5.14.0@aar")
    testImplementation("junit:junit:4.13.2")
}

val rustCoreDir = rootProject.file("rust-core")
val bindingsDir = layout.buildDirectory.dir("generated/source/uniffi")
val cargoBin = File(System.getProperty("user.home"), ".cargo/bin")
val cargoExecutable = File(cargoBin, "cargo")
val cargoPath = listOf(cargoBin.absolutePath, System.getenv("PATH").orEmpty())
    .joinToString(File.pathSeparator)
val androidSdk = System.getenv("ANDROID_HOME") ?: "${System.getProperty("user.home")}/Android/Sdk"
val androidNdk = System.getenv("ANDROID_NDK_HOME") ?: "$androidSdk/ndk/27.2.12479018"

android.sourceSets.getByName("main").java.srcDir(bindingsDir)

val buildRustHost by tasks.registering(Exec::class) {
    workingDir = rustCoreDir
    environment("PATH", cargoPath)
    commandLine(cargoExecutable.absolutePath, "build", "--lib")
    inputs.files(fileTree(rustCoreDir) { include("**/*.rs", "Cargo.toml", "Cargo.lock") })
    outputs.file(rustCoreDir.resolve("target/debug/liblumisera_core.so"))
}

val generateUniFfiBindings by tasks.registering(Exec::class) {
    dependsOn(buildRustHost)
    workingDir = rustCoreDir
    environment("PATH", cargoPath)
    commandLine(
        cargoExecutable.absolutePath, "run", "--bin", "uniffi-bindgen", "--",
        "generate", "--library", "target/debug/liblumisera_core.so",
        "--language", "kotlin", "--out-dir",
        bindingsDir.get().asFile.absolutePath, "--config", "uniffi.toml"
    )
    inputs.file(rustCoreDir.resolve("uniffi.toml"))
    inputs.file(rustCoreDir.resolve("target/debug/liblumisera_core.so"))
    outputs.dir(bindingsDir)
}

val buildRustAndroid by tasks.registering(Exec::class) {
    workingDir = rustCoreDir
    environment("PATH", cargoPath)
    environment("ANDROID_HOME", androidSdk)
    environment("ANDROID_NDK_HOME", androidNdk)
    commandLine(
        cargoExecutable.absolutePath, "ndk",
        "-t", "arm64-v8a",
        "-t", "armeabi-v7a",
        "-t", "x86_64",
        "-o", layout.projectDirectory.dir("src/main/jniLibs").asFile.absolutePath,
        "build", "--release"
    )
    inputs.files(fileTree(rustCoreDir) { include("**/*.rs", "Cargo.toml", "Cargo.lock") })
    outputs.dir(layout.projectDirectory.dir("src/main/jniLibs"))
}

tasks.named("preBuild").configure {
    dependsOn(generateUniFfiBindings, buildRustAndroid)
}

val copyReleaseApk by tasks.registering(Copy::class) {
    from(layout.buildDirectory.file("outputs/apk/release/app-release.apk"))
    into(rootProject.layout.projectDirectory.dir("release"))
    rename { "Lumisera-Downloader-v9.9.1999.apk" }
}

tasks.matching { it.name == "assembleRelease" }.configureEach {
    finalizedBy(copyReleaseApk)
}
