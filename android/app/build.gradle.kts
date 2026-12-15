import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.devrana.gpsscanner"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ais140.simulator"
        minSdk = 24
        targetSdk = 35
        val ciVersionCode = providers.gradleProperty("appVersionCode").orNull?.toIntOrNull() ?: 1
        versionCode = ciVersionCode
        versionName = "1.0.$ciVersionCode"

        val localProps = Properties().apply {
            val propsFile = rootProject.file("local.properties")
            if (propsFile.exists()) propsFile.inputStream().use { load(it) }
        }
        fun escapeBuildConfig(raw: String): String =
            raw.replace("\\", "\\\\").replace("\"", "\\\"")

        val defaultPortalUser = providers.gradleProperty("portalDefaultUser").orNull
            ?: System.getenv("PORTAL_DEFAULT_USER")
            ?: localProps.getProperty("portal.defaultUser", "")
        val defaultPortalPass = providers.gradleProperty("portalDefaultPass").orNull
            ?: System.getenv("PORTAL_DEFAULT_PASS")
            ?: localProps.getProperty("portal.defaultPass", "")

        buildConfigField("String", "PORTAL_DEFAULT_USER", "\"${escapeBuildConfig(defaultPortalUser)}\"")
        buildConfigField("String", "PORTAL_DEFAULT_PASS", "\"${escapeBuildConfig(defaultPortalPass)}\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")

    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")

    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
