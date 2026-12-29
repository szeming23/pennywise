import com.android.build.api.artifact.SingleArtifact

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.pennywise.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.pennywise.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

// Keep this list short: everything here can see your financial data.
dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
}

/**
 * Fails the build if the final app, libraries included, asks for any permission.
 * In particular, without INTERNET Android does not let the app open a network connection.
 */
abstract class VerifyPermissions : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val manifest: RegularFileProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val requested = Regex("""<uses-permission[^>]*android:name="([^"]+)"""")
            .findAll(manifest.get().asFile.readText()).map { it.groupValues[1] }.toList()
        // A private permission androidx defines for this app alone. It grants no access to anything.
        val unexpected = requested.filterNot { it.endsWith(".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION") }
        if (unexpected.isNotEmpty()) throw GradleException("Unexpected permissions in the final app: $unexpected")
        report.get().asFile.writeText("OK. Requested: $requested\n")
    }
}

androidComponents.onVariants { variant ->
    val name = variant.name.replaceFirstChar { it.uppercase() }
    val verify = tasks.register<VerifyPermissions>("verify${name}Permissions") {
        manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
        report.set(layout.buildDirectory.file("reports/permissions-${variant.name}.txt"))
    }
    tasks.matching { it.name == "package$name" || it.name == "package${name}Bundle" }.configureEach { dependsOn(verify) }
}
