import com.android.build.api.variant.LibraryAndroidComponentsExtension

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// Tailscale (docs/plugins.md → Tailscale), part of every build: the node (go/) is built per ABI by go/build.sh into
// build/go/jniLibs; the ABIs are gradle.properties' navi.tailnetAbis.
val tailnetAbis: List<String> = providers.gradleProperty("navi.tailnetAbis").get().split(',').map { it.trim() }.filter { it.isNotEmpty() }

android {
    namespace = "ch.pburkhalter.navitv.plugin.tailscale"
    compileSdk = 36
    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // JVM unit tests: android.jar's stubs (Log, Looper) answer defaults instead of throwing.
    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        freeCompilerArgs.addAll("-Xno-param-assertions", "-Xno-call-assertions", "-Xno-receiver-assertions")
    }
}

/** Runs go/build.sh: libnavitailnet.so for [abis] into [outputDir]/<abi>/ (up to date while the Go sources are). */
abstract class GoLibrary : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: DirectoryProperty
    @get:Input abstract val abis: ListProperty<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val exec: ExecOperations

    @TaskAction fun build() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        exec.exec { commandLine(listOf("bash", sources.file("build.sh").get().asFile.path, out.path) + abis.get()) }
    }
}

val goLibrary = tasks.register<GoLibrary>("buildTailnetLibrary") {
    sources.set(layout.projectDirectory.dir("go"))
    abis.set(tailnetAbis)
    outputDir.set(layout.buildDirectory.dir("go/jniLibs"))
}

extensions.getByType<LibraryAndroidComponentsExtension>().onVariants { variant ->
    variant.sources.jniLibs?.addGeneratedSourceDirectory(goLibrary, GoLibrary::outputDir)
}

dependencies {
    implementation(project(":core"))
    // Tests only, nothing ships. Android's own org.json (the AOSP copy; android.jar only has stubs).
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.vaadin.external.google:android-json:0.0.20131108.vaadin1")
}
