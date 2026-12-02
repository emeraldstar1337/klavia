plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "dev.klavia.ime"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.klavia.ime"
        minSdk = 26
        targetSdk = 36
        versionCode = 6
        versionName = "1.0.0-alpha06"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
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
