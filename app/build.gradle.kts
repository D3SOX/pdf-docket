import java.io.ByteArrayInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.detekt)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "me.d3sox.pdfwallet"
    compileSdk = 37

    defaultConfig {
        applicationId = "me.d3sox.pdfwallet"
        minSdk = 24
        targetSdk = 37
        // Bump both before tagging a release. The release workflow checks that the tag matches versionName,
        // and F-Droid reads both from here to detect updates.
        versionCode = 870
        versionName = "1.16.0"

        testInstrumentationRunner = "me.d3sox.pdfwallet.HiltTestRunner"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
    }

    androidResources {
        generateLocaleConfig = true
    }

    dependenciesInfo {
        // F-Droid rejects APKs with this Google-encrypted block, Play still gets it from the App Bundle
        includeInApk = false
    }

    packaging {
        jniLibs {
            // Stripping depends on the installed NDK, keeping the prebuilt libraries as they are makes the APK reproducible
            keepDebugSymbols += "**/*.so"
        }
    }

    lint {
        warningsAsErrors = true
        checkDependencies = true
    }

    buildTypes {
        debug {
            versionNameSuffix = "-debug"
        }
        release {
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")

            // Without the keystore secret, e.g. on F-Droid's build server, the APK stays unsigned
            System.getenv("RELEASE_KEYSTORE_PROPERTIES")?.let { properties ->
                val keystoreProperties = Properties()
                keystoreProperties.load(ByteArrayInputStream(properties.toByteArray()))
                signingConfig = signingConfigs.create("release") {
                    keyAlias = keystoreProperties.getProperty("KEY_ALIAS")
                    keyPassword = keystoreProperties.getProperty("KEY_PASSWORD")
                    storeFile = rootProject.file("credentials/keystore.jks")
                    storePassword = keystoreProperties.getProperty("STORE_PASSWORD")
                }
            }
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    sourceSets {
        // for MigrationTestHelper. Robolectric tests only see the assets of the app, so debug builds include the schemas.
        getByName("debug").assets.directories += "$projectDir/schemas"
        getByName("androidTest").assets.directories += listOf("testdata_generic", "testdata_1d", "testdata_2d")
            .map { rootProject.file(it).path }
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        allWarningsAsErrors = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
}

dependencies {
    coreLibraryDesugaring(libs.android.desugar.jdk.libs)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.layout)
    implementation(libs.androidx.compose.material3.adaptive.navigation3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.room.ktx)
    implementation(libs.com.github.markusfisch.zxing.cpp)
    implementation(libs.com.google.dagger.hilt.android)
    implementation(libs.com.tom.roush.pdfbox.android)
    implementation(libs.io.github.panpf.zoomimage.compose)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.org.bouncycastle.bcprov.jdk15to18)
    // pdfbox needs these two as well, but asks for an outdated version
    implementation(libs.org.bouncycastle.bcpkix.jdk15to18)
    implementation(libs.org.bouncycastle.bcutil.jdk15to18)
    implementation(libs.org.jetbrains.kotlinx.coroutines.android)
    implementation(libs.sh.calvin.reorderable)
    ksp(libs.androidx.room.compiler)
    ksp(libs.com.google.dagger.hilt.compiler)

    debugImplementation(libs.com.squareup.leakcanary.android)

    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.test.ext.junit.ktx)
    testImplementation(libs.com.google.dagger.hilt.androidtesting)
    testImplementation(libs.io.kotest.assertions.core)
    testImplementation(libs.org.jetbrains.kotlinx.coroutines.test)
    testImplementation(libs.org.robolectric)
    kspTest(libs.com.google.dagger.hilt.compiler)

    androidTestImplementation(libs.androidx.test.ext.junit.ktx)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.com.google.dagger.hilt.androidtesting)
    androidTestImplementation(libs.io.kotest.assertions.core)
    androidTestImplementation(libs.org.jetbrains.kotlinx.coroutines.test)
    kspAndroidTest(libs.com.google.dagger.hilt.compiler)
}
