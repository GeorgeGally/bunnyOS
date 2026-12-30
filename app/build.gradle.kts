import java.io.ByteArrayOutputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val wornFaces = tasks.register<Sync>("wornFaces") {
    val res = rootProject.file("watchface/src/main/res")
    into(layout.buildDirectory.dir("generated/wornFaces"))
    into("watchface") {
        from(res.resolve("raw/watchface.xml"), res.resolve("drawable-nodpi"))
        // the picker's icons; the always-on art stays, the clock in the app sleeps as the face does
        exclude("icon_*", "preview.png")
    }
}

// The face the app puts on the watch itself (faces/FacePush.kt), and the token Google's checker gives a face that passes.
val faceChecker: Configuration by configurations.creating
val pushFace = tasks.register<PushFace>("pushFace") {
    dependsOn(":pushface:assembleRelease")
    face = project(":pushface").layout.buildDirectory.file("outputs/apk/release/pushface-release.apk")
    checker.from(faceChecker)
    out = layout.buildDirectory.dir("generated/pushFace")
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(wornFaces, pushFace) }

abstract class PushFace @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val face: RegularFileProperty
    @get:Classpath abstract val checker: ConfigurableFileCollection
    @get:OutputDirectory abstract val out: DirectoryProperty

    @TaskAction
    fun check() {
        val said = ByteArrayOutputStream()
        exec.javaexec {
            classpath(checker)
            mainClass = "com.google.android.wearable.watchface.validator.cli.DwfValidation"
            args("--apk_path=${face.get().asFile}", "--package_name=com.bunnyos")
            standardOutput = said
            isIgnoreExitValue = true
        }
        val token = Regex("generated token: (\\S+)").find(said.toString())?.groupValues?.get(1)
            ?: throw GradleException("the watch would refuse the face:\n$said")
        val to = out.get().asFile.resolve("pushface").apply { mkdirs() }
        face.get().asFile.copyTo(to.resolve("clock.apk"), overwrite = true)
        to.resolve("token.txt").writeText(token)
    }
}

// The voice server is private, so it is never in the repository: local.properties, then -P, then the environment. See README.
val serverUrl: String = run {
    val name = "bunnyos.server.url"
    val local = Properties().apply {
        providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText.orNull?.let { load(it.reader()) }
    }
    val url = sequenceOf(local.getProperty(name), providers.gradleProperty(name).orNull, providers.environmentVariable("BUNNYOS_SERVER_URL").orNull)
        .mapNotNull { it?.trim()?.trimEnd('/') }.firstOrNull { it.isNotEmpty() }.orEmpty()
    require(url.isEmpty() || url.matches(Regex("https://[A-Za-z0-9.-]+(:[0-9]+)?"))) { "$name must be a plain https origin" }
    url
}

android {
    namespace = "com.bunnyos"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bunnyos"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // Non-secret project configuration only; no credentials in the APK.
        listOf("BUNNYTALK_ORIGIN", "BUNNY_FCM_APP_ID", "BUNNY_FCM_API_KEY", "BUNNY_FCM_PROJECT", "BUNNY_FCM_SENDER").forEach { name ->
            val value = providers.gradleProperty(name).orElse("").get()
            require(value.matches(Regex("[A-Za-z0-9_:/.-]*"))) { "Invalid BunnyTalk build configuration" }
            buildConfigField("String", name, "\"$value\"")
        }
    }

    defaultConfig.buildConfigField("String", "BUNNYOS_SERVER_URL", "\"$serverUrl\"")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions { unitTests.isReturnDefaultValues = true }

    // the clock in the app draws the system face's own scenes (faces/WornFace.kt)
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/wornFaces").get().asFile)
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/pushFace").get().asFile)

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        // Release-like build for the watch: R8 + resource shrinking, signed with the debug key so it
        // installs with `adb install`. `:app:assembleRelease`; debug builds are unchanged.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("com.google.guava:guava:31.1-android")
    implementation("androidx.concurrent:concurrent-futures-ktx:1.2.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("com.google.firebase:firebase-messaging:24.1.2")
    implementation("androidx.health:health-services-client:1.0.0")
    implementation("androidx.wear:wear:1.3.0")
    // keeps the sleeping clock on screen instead of the watch going back to its own face (SleepClock.kt)
    implementation("androidx.wear:wear-ongoing:1.0.0")
    // installs the baseline profile (this app's and Compose's) so first launch is not interpreted
    implementation("androidx.profileinstaller:profileinstaller:1.4.0")
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("androidx.wear.watchface:watchface-complications-data-source:1.2.1")
    // alone: its pom would lift every other watchface library to an alpha
    implementation("androidx.wear.watchface:watchface-push:1.3.0-alpha07") { isTransitive = false }
    faceChecker("com.google.android.wearable.watchface.validator:validator-push-cli:1.1.0-alpha01") { isTransitive = false }
    testImplementation("junit:junit:4.13")
    testImplementation("org.json:json:20240303")
}
