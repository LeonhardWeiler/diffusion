import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    id("kotlin-parcelize")
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "io.github.leonhardweiler.diffusion"

    compileSdk = 37
    buildToolsVersion = "37.0.0"

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    defaultConfig {
        applicationId = "io.github.leonhardweiler.diffusion"
        minSdk = 30

        versionCode = 18
        versionName = "26.05.1"

        buildConfigField(
            "String",
            "GIT_HASH",
            "\"${providers.exec { commandLine("git", "rev-parse", "HEAD") }.standardOutput.asText.get().trim()}\""
        )

        // android.util.Log throws in JVM tests unless its methods return a default
        testOptions.unitTests.isReturnDefaultValues = true
    }

    signingConfigs {
        // need this because debug key is machine dependent
        create("nightly") {
            keyAlias = "key0"
            keyPassword = "123456"
            storeFile = file("nightly-signing-key.jks")
            storePassword = "123456"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }

        create("nightly") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("nightly")
            applicationIdSuffix = ".nightly"
        }

        debug {
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("nightly")
        }
    }

    bundle {
        language.enableSplit = false
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    lint {
        warningsAsErrors = true
        checkReleaseBuilds = false

        // new releases of others must not break the build
        disable += listOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")

        // JGit and jsch reference parts of the jdk that Android lacks, in branches never reached here
        disable += "InvalidPackage"
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/{AL2.0,LGPL2.1,LICENSE*,NOTICE*,DEPENDENCIES}",
                "META-INF/versions/**",
                // 1.2 MB of tables nothing uses; R8 shrinks classes, not resources
                "org/bouncycastle/pqc/**",
            )
        }
    }
}

baselineProfile {
    // one profile for release and nightly
    mergeIntoMain = true
}

androidComponents {
    onVariants { variant ->
        // they inherit the release signing, whose key is not in the repository
        if (variant.name.startsWith("nonMinified") || variant.name.startsWith("benchmark")) {
            variant.signingConfig.setConfig(android.signingConfigs.getByName("nightly"))
        }
    }
}

kotlin {
    jvmToolchain(21)

    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        allWarningsAsErrors = true
    }
}

dependencies {
    // AndroidX Core
    implementation(libs.core.ktx)
    // installs the recorded baseline profile on first run
    implementation(libs.profileinstaller)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.runtime.compose)
    // viewModel() and LocalViewModelStoreOwner, which ui/navigation scopes per screen
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.activity.compose)
    implementation(libs.datastore.preferences)

    val composeBom = platform(libs.compose.bom)

    // Compose
    implementation(composeBom)
    compileOnly(composeBom)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)

    // every variant compiles the previews, only debug carries them
    compileOnly(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.ui.tooling)

    // Markdown
    implementation(libs.compose.markdown.core)
    implementation(libs.compose.markdown.renderer)
    implementation(libs.compose.markdown.android)

    // Git. com.jcraft:jsch is abandoned; the fork knows ed25519
    implementation(libs.jgit)
    implementation(libs.jgit.ssh.jsch) {
        exclude(group = "com.jcraft", module = "jsch")
    }
    implementation(libs.jsch)
    // generates the ed25519 keys
    implementation(libs.bouncycastle)
    // JGit logs through slf4j and says so loudly when nothing is bound
    implementation(libs.slf4j.simple)

    // reads photos on the phone; the model comes with Play services, not with the app
    implementation(libs.mlkit.text)

    // unit test
    testImplementation(kotlin("test"))
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.coroutines.test)

    // the profile itself, recorded on a device
    baselineProfile(project(":baselineprofile"))
}
