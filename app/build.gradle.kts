import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("app.cash.paparazzi")
}

android {
    namespace = "local.salt.netease"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "local.salt.netease"
        minSdk = 24
        targetSdk = 35
        versionCode = 14
        versionName = "1.0.0-beta.8"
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
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    buildFeatures {
        compose = true
        aidl = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }
}

dependencies {
    compileOnly("de.robv.android.xposed:api:82")
    implementation(project(":ncmapi"))
    implementation("com.google.zxing:core:3.5.3")
    implementation("io.github.moriafly:salt-ui:3.1.0")
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation("androidx.datastore:datastore-preferences:1.2.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.10.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    debugImplementation("androidx.compose.ui:ui-tooling:1.13.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.4.20")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.13.0")
    testImplementation("app.cash.paparazzi:paparazzi:2.0.0-alpha06")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.13.0")
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    systemProperty("robolectric.download.lock", "$projectDir/build/robolectric-download.lock")
    systemProperty("robolectric.dependency.dir", "$projectDir/build/robolectric")
    doFirst {
        val agentHome = System.getenv("GRADLE_USER_HOME") ?: "$rootDir/.gradle-home"
        val agent = fileTree("$agentHome/caches/modules-2/files-2.1/net.bytebuddy/byte-buddy-agent") {
            include("**/*.jar")
        }.files.firstOrNull()
        if (agent != null) {
            jvmArgs("-javaagent:${agent.absolutePath}")
        }
    }
}
