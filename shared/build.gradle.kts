import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
    id("com.android.kotlin.multiplatform.library")
}

@OptIn(ExperimentalWasmDsl::class)
kotlin {
    android {
        namespace = "dev.bot.ineffa.voltear.shared"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 24

        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        }
    }

    wasmJs {
        binaries.executable()
        browser()
    }

    sourceSets {
        commonMain.dependencies {
            implementation(kotlin("stdlib"))
            implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            implementation(compose.runtime)
            implementation(compose.ui)
            implementation(compose.foundation)
            implementation("top.yukonga.miuix.kmp:miuix-ui:0.9.5-rc06")
            implementation("top.yukonga.miuix.kmp:miuix-icons-symbol:0.9.5-rc06")
        }
    }
}
