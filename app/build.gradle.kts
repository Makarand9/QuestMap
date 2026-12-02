import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
val appVersion = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }
val releaseStore = providers.environmentVariable("WAYPOINT_KEYSTORE").orNull

android {
    namespace = "com.waypoint.app"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.questmap.app"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersion.getProperty("VERSION_CODE").toInt()
        versionName = appVersion.getProperty("VERSION_NAME")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true; buildConfig = true }
    signingConfigs {
        if (releaseStore != null) create("distribution") {
            storeFile = file(releaseStore)
            storePassword = providers.environmentVariable("WAYPOINT_STORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("WAYPOINT_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("WAYPOINT_KEY_PASSWORD").get()
        }
    }
    buildTypes {
        create("preview") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
            matchingFallbacks += listOf("debug")
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            // A release without distribution credentials stays unsigned.
            signingConfig = if (releaseStore != null) signingConfigs.getByName("distribution") else null
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    testBuildType = providers.gradleProperty("testBuildType").getOrElse("debug")
    testOptions.unitTests.isIncludeAndroidResources = true
    sourceSets.getByName("preview").kotlin.directories += "src/debug/java"
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17; isCoreLibraryDesugaringEnabled = true }
    androidResources { noCompress += listOf("mp3", "m4a") }
    packaging {
        // Older installed updaters reject APKs above 150 MiB. Keep every ABI while
        // compressing native libraries in the download; Android extracts them on install.
        jniLibs.useLegacyPackaging = true
        resources.excludes += listOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "/META-INF/DEPENDENCIES",
            "/META-INF/INDEX.LIST",
            "/META-INF/NOTICE*",
            "/META-INF/LICENSE*"
        )
    }
}
androidComponents.beforeVariants { variant ->
    variant.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.apply {
        enable = true
        includeAndroidResources = true
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
dependencies {
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.graphhopper:graphhopper-core:9.1") {
        exclude(group = "org.slf4j", module = "slf4j-api")
    }
    ksp("androidx.room:room-compiler:2.8.5")
    androidTestImplementation("androidx.room:room-testing:2.8.5")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // The default 13.x artifact uses Vulkan; OpenGL ES keeps older devices supported.
    implementation("org.maplibre.gl:android-sdk-opengl:13.7.1")
    implementation("com.google.android.filament:filament-android:1.56.0")
    implementation("com.google.android.filament:gltfio-android:1.56.0")
    implementation("com.google.android.filament:filament-utils-android:1.56.0")
    implementation("com.stadiamaps.ferrostar:core:0.59.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.google.android.gms:play-services-location:21.4.0")
    implementation("androidx.car.app:app:1.9.0-alpha03")
    implementation("androidx.car.app:app-projected:1.9.0-alpha03")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.5.1")
    testImplementation("org.json:json:20260814")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.car.app:app-testing:1.9.0-alpha03") {
        // Robolectric belongs to local JVM tests. On a device it causes
        // ActivityScenario to select ShadowLooper without a sandbox.
        exclude(group = "org.robolectric")
    }
    debugImplementation("androidx.compose.ui:ui-tooling")
}
