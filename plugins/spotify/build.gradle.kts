plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ch.pburkhalter.navitv.plugin.spotify"
    compileSdk = 36
    defaultConfig { minSdk = 29 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // JVM tests: android.util.Log and friends answer defaults instead of throwing ("Stub!").
    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        freeCompilerArgs.addAll("-Xno-param-assertions", "-Xno-call-assertions", "-Xno-receiver-assertions")
    }
}

dependencies {
    implementation(project(":core"))
    // Tests only, nothing ships.
    testImplementation("junit:junit:4.13.2")
    // Android's own org.json (the AOSP copy; android.jar only has stubs), so the tests see the box's semantics:
    // optString on JSON null gives "null", getString converts numbers, "/" is escaped.
    testImplementation("com.vaadin.external.google:android-json:0.0.20131108.vaadin1")
}
