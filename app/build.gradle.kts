import java.util.jar.Attributes
import java.util.jar.JarOutputStream
import java.util.jar.Manifest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

android {
    namespace = "dev.mobileworkbench"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.mobileworkbench"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("boolean", "AGENT_LAB", (providers.gradleProperty("agentLab").orNull == "true").toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources { excludes += setOf("META-INF/DEPENDENCIES") } }
    lint { abortOnError = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.noties.markwon:core:4.6.2")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.04.01"))
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Windows Java launchers can read a UTF-8 @argfile using the system code page.
// Resolve non-ASCII test classpaths through escaped file URIs instead.
if (System.getProperty("os.name").startsWith("Windows") && rootDir.path.any { it.code > 127 }) {
    tasks.withType<Test>().configureEach {
        doFirst {
            val manifest = Manifest()
            manifest.mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
            manifest.mainAttributes[Attributes.Name.CLASS_PATH] = classpath.files.joinToString(" ") {
                it.toURI().toASCIIString()
            }
            val jar = File.createTempFile("pocket-test-", ".jar")
            jar.deleteOnExit()
            JarOutputStream(jar.outputStream(), manifest).use { }
            classpath = files(jar)
        }
    }
}

tasks.register("runtimeInventory") {
    val output = layout.buildDirectory.file("reports/runtime-dependencies.txt")
    outputs.file(output)
    doLast {
        val configs = listOf("releaseRuntimeClasspath", "debugRuntimeClasspath")
        output.get().asFile.apply {
            parentFile.mkdirs()
            writeText(configs.joinToString("\n") { name ->
                "# " + name + "\n" + configurations[name].resolvedConfiguration.resolvedArtifacts
                    .map { it.moduleVersion.id.toString() }.distinct().sorted().joinToString("\n") + "\n"
            })
        }
    }
}
