import com.android.build.api.dsl.LibraryExtension

plugins {
    id("com.android.library")
    alias(libs.plugins.ksp)
}

extensions.configure<LibraryExtension> {
    namespace = "com.litus_animae.refitted.room"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        minSdk = 26

        ksp {
            arg("room.schemaLocation", "$projectDir/schemas")
            arg("room.expandProjection", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            freeCompilerArgs.add("-opt-in=kotlin.RequiresOptIn")
        }
    }

    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
        }
    }
}

dependencies {
    // Module dependencies
    api(project(":data"))

    // Core dependencies
    api(libs.javax.inject)

    // Kotlin
    api(libs.kotlinx.coroutines.core)

    // Hilt
    api(libs.dagger.hilt.android)
    ksp(libs.dagger.hilt.android.compiler)
    constraints {
        // Hilt lags new Kotlin metadata: https://github.com/google/dagger/issues/5415
        ksp(libs.kotlin.metadataJvm)
    }

    // Room (exposed as api - :app repository implementations use these)
    api(libs.androidx.room.common)
    api(libs.androidx.room.runtime)
    api(libs.androidx.room.paging)
    api(libs.androidx.sqlite)
    ksp(libs.androidx.room.compiler)

    // Paging (exposed as api - :app repository implementations use these)
    api(libs.androidx.paging.common)

    // Testing
    testImplementation(platform(libs.junit))
    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.bundles.junit.runtime)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.truth)
}
