plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass.set("dev.klavia.dictcompiler.MainKt")
}

dependencies {
    testImplementation(libs.junit4)
}
