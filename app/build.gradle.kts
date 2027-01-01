plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Your own key, if the build has one. Without it the test key is used, which everybody has.
val ownKey = System.getenv("SIGNING_KEYSTORE")?.takeIf { it.isNotBlank() }?.let(::file)
val ownPassword = System.getenv("SIGNING_PASSWORD")?.trim()

android {
    namespace = "com.blackshadowde.foldo"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.blackshadowde.foldo"
        // Android 11: the first one where a file manager can be allowed to see all files.
        minSdk = 30
        targetSdk = 36
        versionCode = 3
        versionName = "0.3.0"
        ndk { abiFilters += System.getenv("ABI")?.takeIf { it.isNotBlank() } ?: "arm64-v8a" }
    }

    signingConfigs {
        create("test") {
            storeFile = rootProject.file("signing/test.keystore")
            storePassword = "android"
            keyAlias = "test"
            keyPassword = "android"
        }
        if (ownKey != null) {
            create("own") {
                storeFile = ownKey
                storePassword = ownPassword
                keyAlias = System.getenv("SIGNING_ALIAS")
                keyPassword = ownPassword
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("test")
            applicationIdSuffix = ".debug"
        }
        release {
            signingConfig = signingConfigs.getByName(if (ownKey != null) "own" else "test")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    lint { checkReleaseBuilds = false }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "3g"
                it.testLogging.events("started", "passed", "failed")
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            }
        }
    }

    packaging {
        resources.excludes += "META-INF/{AL2.0,LGPL2.1}"
        resources.excludes += "**/*.proto"
        resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        resources.pickFirsts += "META-INF/{LICENSE,NOTICE,DEPENDENCIES}*"
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    val compose = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(compose)
    implementation(project(":core-protocol"))
    implementation(project(":discovery-android"))
    implementation(project(":service-android"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    // Films and songs
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    // QR codes
    implementation("com.google.zxing:core:3.5.3")
    // Folders on other computers: WebDAV, FTP, SFTP, Windows shares
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("commons-net:commons-net:3.11.1")
    implementation("com.github.mwiede:jsch:0.2.21")
    implementation("eu.agno3.jcifs:jcifs-ng:2.1.10")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation(compose)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
