plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ch.pburkhalter.navitv.plugin.jellyfin"
    compileSdk = 36
    defaultConfig { minSdk = 31 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // JVM unit tests: android.jar's stubs (Log, I18n's Resources) answer defaults instead of throwing.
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
    testImplementation("junit:junit:4.13.2")
    // Android's own org.json (the AOSP copy; android.jar only has stubs), so the tests see the box's semantics:
    // optString on JSON null gives "null", getString converts numbers, "/" is escaped.
    testImplementation("com.vaadin.external.google:android-json:0.0.20131108.vaadin1")
}

// The live check against a real server (LiveServerTest) runs only when tools/jellyfin_check.sh passes a token file.
tasks.withType<Test>().configureEach {
    for ((prop, env) in listOf("tokenFile" to "JELLYFIN_TOKEN_FILE", "url" to "JELLYFIN_URL", "write" to "JELLYFIN_CHECK_WRITE", "deviceId" to "JELLYFIN_DEVICE_ID")) {
        systemProperty("jellyfin.$prop", providers.environmentVariable(env).getOrElse(""))
    }
    systemProperty("jellyfin.report", layout.buildDirectory.file("jellyfin-check.txt").get().asFile.absolutePath)
}
