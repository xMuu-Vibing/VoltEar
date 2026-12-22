import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
}

abstract class GenerateAppInfoTask : DefaultTask() {
    @get:Input
    abstract val versionName: Property<String>

    @get:Input
    abstract val versionCode: Property<Int>

    @get:Input
    abstract val kotlinVersion: Property<String>

    @get:Input
    abstract val composeVersion: Property<String>

    @get:Input
    abstract val miuixVersion: Property<String>

    @get:Input
    abstract val coroutinesVersion: Property<String>

    @get:Input
    abstract val datetimeVersion: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val target = outputDir.file("dev/bot/ineffa/voltear/shared/AppInfo.kt").get().asFile
        target.parentFile.mkdirs()
        target.writeText(
            """
            package dev.bot.ineffa.voltear.shared

            /** Generated from gradle/libs.versions.toml. Do not edit manually. */
            object AppInfo {
                const val VERSION_NAME: String = "${versionName.get()}"
                const val VERSION_CODE: Int = ${versionCode.get()}
                const val VERSION_LABEL: String = "${'$'}VERSION_NAME（${'$'}VERSION_CODE）"
                const val KOTLIN_VERSION: String = "${kotlinVersion.get()}"
                const val COMPOSE_VERSION: String = "${composeVersion.get()}"
                const val MIUIX_VERSION: String = "${miuixVersion.get()}"
                const val COROUTINES_VERSION: String = "${coroutinesVersion.get()}"
                const val DATETIME_VERSION: String = "${datetimeVersion.get()}"
            }
            """.trimIndent() + "\n",
        )
    }
}

val generateAppInfo = tasks.register<GenerateAppInfoTask>("generateAppInfo") {
    versionName.set(libs.versions.app.version.name)
    versionCode.set(libs.versions.app.version.code.map { it.toInt() })
    kotlinVersion.set(libs.versions.kotlin)
    composeVersion.set(libs.versions.compose.multiplatform)
    miuixVersion.set(libs.versions.miuix)
    coroutinesVersion.set(libs.versions.coroutines)
    datetimeVersion.set(libs.versions.datetime)
    outputDir.set(layout.buildDirectory.dir("generated/voltear/commonMain/kotlin"))
}

@OptIn(ExperimentalWasmDsl::class)
kotlin {
    android {
        namespace = "dev.bot.ineffa.voltear.shared"
        compileSdk {
            version = release(libs.versions.compile.sdk.asProvider().get().toInt()) {
                minorApiLevel = libs.versions.compile.sdk.minor.get().toInt()
            }
        }
        minSdk = libs.versions.min.sdk.get().toInt()

        withHostTest {}

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    wasmJs {
        binaries.executable()
        browser()
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateAppInfo.flatMap { it.outputDir })
            dependencies {
                implementation(kotlin("stdlib"))
                implementation(libs.kotlinx.datetime)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.compose.runtime)
                implementation(libs.compose.ui)
                implementation(libs.compose.foundation)
                implementation(libs.compose.animation)
                implementation(libs.miuix.ui)
                implementation(libs.miuix.icons.symbol)
            }
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.kotlinx.coroutines.android)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
