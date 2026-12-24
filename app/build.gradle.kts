import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// A versão tem uma única fonte: a primeira linha de assets/historico.txt
val appVersion = file("src/main/assets/historico.txt").readLines().first().substringBefore("|").trim()

android {
    namespace = "com.willian.nextdownload"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.willian.nextdownload"
        minSdk = 29
        targetSdk = 34
        versionCode = System.getenv("VERSION_CODE")?.toInt() ?: 1
        versionName = appVersion
        val today = LocalDate.now(ZoneId.of("America/Sao_Paulo")).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        buildConfigField("String", "BUILD_DATE", "\"$today\"")
        ndk { abiFilters += "arm64-v8a" }
    }

    // NUNCA troque esta chave: sem ela as atualizações não instalam por cima.
    signingConfigs {
        create("fixed") {
            storeFile = file("nextdownload.jks")
            storePassword = "nekHaUHxuLxZbMlXjOD1pK6apAsz"
            keyAlias = "nextdownload"
            keyPassword = "nekHaUHxuLxZbMlXjOD1pK6apAsz"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("fixed") }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixed")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        // o yt-dlp precisa dos binários extraídos no aparelho
        jniLibs { useLegacyPackaging = true }
    }
    lint { checkReleaseBuilds = false }
}

dependencies {
    val youtubedl = "0.18.1"
    implementation("io.github.junkfood02.youtubedl-android:library:$youtubedl")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:$youtubedl")

    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.6")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
}
