plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

android {
    namespace = "dev.bot.ineffa.voltear"

    val signingStoreFile = providers.environmentVariable("ANDROID_KEYSTORE_FILE")
    val signingStorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD")
    val signingKeyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS")
    val signingKeyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD")
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.bot.ineffa.voltear"
        minSdk = 24
        targetSdk = 36
        versionCode = 87
        versionName = "3.35.2"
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
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

dependencies {
    implementation(project(":shared"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    implementation("org.jetbrains.compose.runtime:runtime:1.13.0")
    implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
    implementation("org.jetbrains.compose.ui:ui:1.13.0")
    implementation("org.jetbrains.compose.animation:animation:1.13.0")

    implementation("top.yukonga.miuix.kmp:miuix-ui:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol:0.9.5-rc06")
}
