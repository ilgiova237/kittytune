plugins { alias(libs.plugins.android.application) }

android {
    namespace = "com.alananasss.kittytune.baselineprofile"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "com.alananasss.kittytune.baselineprofile"
        minSdk = 28
        targetSdk = 37
        versionCode = 1
        versionName = "1"
    }
    sourceSets.getByName("main").kotlin.directories += "build/generated/warm-src"
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) } }

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.junit)
    implementation(libs.androidx.uiautomator)
    implementation("androidx.test:runner:1.7.0")
}
