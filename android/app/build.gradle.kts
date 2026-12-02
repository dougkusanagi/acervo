import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Lê valores padrão de Cloudflare D1 do .env da raiz, se existir (facilita o primeiro uso local).
val envRaiz = Properties().apply {
    val arquivo = rootProject.file("../.env")
    if (arquivo.exists()) {
        arquivo.readLines().forEach { linha ->
            val limpa = linha.trim()
            if (limpa.isNotEmpty() && !limpa.startsWith("#") && limpa.contains("=")) {
                val (k, v) = limpa.split("=", limit = 2)
                setProperty(k.trim(), v.trim())
            }
        }
    }
}

fun buildStringField(chave: String): String {
    val valor = envRaiz.getProperty(chave, "").replace("\\", "\\\\").replace("\"", "\\\"")
    return "\"$valor\""
}

android {
    namespace = "br.com.acervo.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "br.com.acervo.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        buildConfigField("String", "DEFAULT_CF_ACCOUNT_ID", buildStringField("CLOUDFLARE_ACCOUNT_ID"))
        buildConfigField("String", "DEFAULT_CF_D1_ID", buildStringField("CLOUDFLARE_D1_DATABASE_ID"))
        buildConfigField("String", "DEFAULT_CF_API_TOKEN", buildStringField("CLOUDFLARE_API_TOKEN"))
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.04.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
