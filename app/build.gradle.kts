import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

android {
    namespace = "dev.bot.ineffa.voltear"

    val signingStoreFile = providers.environmentVariable("ANDROID_KEYSTORE_FILE")
    val signingStorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD")
    val signingKeyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS")
    val signingKeyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD")
    compileSdk {
        version = release(libs.versions.compile.sdk.asProvider().get().toInt()) {
            minorApiLevel = libs.versions.compile.sdk.minor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "dev.bot.ineffa.voltear"
        minSdk = libs.versions.min.sdk.get().toInt()
        targetSdk = libs.versions.target.sdk.get().toInt()
        versionCode = libs.versions.app.version.code.get().toInt()
        versionName = libs.versions.app.version.name.get()
    }

    signingConfigs {
        if (signingStoreFile.isPresent && signingStorePassword.isPresent &&
            signingKeyAlias.isPresent && signingKeyPassword.isPresent
        ) {
            create("ciRelease") {
                storeFile = file(signingStoreFile.get())
                storePassword = signingStorePassword.get()
                keyAlias = signingKeyAlias.get()
                keyPassword = signingKeyPassword.get()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (signingStoreFile.isPresent && signingStorePassword.isPresent &&
                signingKeyAlias.isPresent && signingKeyPassword.isPresent
            ) {
                signingConfig = signingConfigs.getByName("ciRelease")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.compose.animation)

    implementation(libs.miuix.ui)
    implementation(libs.miuix.icons.symbol)
}
