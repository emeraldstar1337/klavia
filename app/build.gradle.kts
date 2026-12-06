import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) {
        file.inputStream().use(::load)
    }
}

fun signingProp(propKey: String, envKey: String): String? =
    keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envKey)?.takeIf { it.isNotBlank() }

val releaseStorePath = signingProp("storeFile", "KLAVIA_KEYSTORE_PATH")
val releaseStorePassword = signingProp("storePassword", "KLAVIA_KEYSTORE_PASSWORD")
val releaseKeyAlias = signingProp("keyAlias", "KLAVIA_KEY_ALIAS")
val releaseKeyPassword = signingProp("keyPassword", "KLAVIA_KEY_PASSWORD")
val releaseKeystoreFile = releaseStorePath?.let { path ->
    val f = file(path)
    if (f.isFile) f else rootProject.file(path).takeIf { it.isFile }
}
val hasReleaseSigning = releaseKeystoreFile != null &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null

android {
    namespace = "dev.klavia.ime"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.klavia.ime"
        minSdk = 26
        targetSdk = 36
        versionCode = 16
        versionName = "1.0.3"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        disable += listOf("GradleDependency", "AndroidGradlePluginVersion")
    }

    androidResources {
        noCompress += listOf("kemo", "kdict")
    }

    sourceSets["main"].assets.directories.add(
        layout.buildDirectory.get().dir("generated/klaviaAssets").asFile.absolutePath,
    )
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose_compiler_config.conf"))
}

val dictCompilerClasspath by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val generatedDictsRoot = layout.buildDirectory.dir("generated/klaviaAssets")
val compileDictionaries by tasks.registering(JavaExec::class) {
    group = "klavia"
    description = "Compiles Apache-2.0 RU/EN plain-text corpora into binary .kdict assets."
    classpath = dictCompilerClasspath
    mainClass.set("dev.klavia.dictcompiler.MainKt")
    val corporaDir = rootProject.file("dict-compiler/corpora")
    inputs.dir(corporaDir)
    outputs.dir(generatedDictsRoot)
    args(
        "--corpora-dir", corporaDir.absolutePath,
        "--out-dir", generatedDictsRoot.get().dir("dicts").asFile.absolutePath,
    )
}

tasks.matching {
    it.name == "preBuild" ||
        (it.name.startsWith("merge") && it.name.endsWith("Assets")) ||
        (it.name.startsWith("generate") && it.name.endsWith("Assets")) ||
        (it.name.startsWith("generate") && it.name.contains("Lint")) ||
        it.name.startsWith("lintAnalyze")
}.configureEach {
    dependsOn(compileDictionaries)
}

dependencies {
    dictCompilerClasspath(project(":dict-compiler"))
    implementation(project(":core-model"))
    implementation(project(":engine"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.graphics.shapes)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.autofill)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
}
