plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.solwhalelabs.phonescanner"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.solwhalelabs.phonescanner"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("offline") {
            dimension = "distribution"
            buildConfigField("boolean", "HAS_PLAY_BILLING", "false")
            buildConfigField("String", "DISTRIBUTION_FLAVOR", "\"offline\"")
        }
        create("play") {
            dimension = "distribution"
            buildConfigField("boolean", "HAS_PLAY_BILLING", "true")
            buildConfigField("String", "DISTRIBUTION_FLAVOR", "\"play\"")
        }
    }

    // Optional Play upload signing. Only active when all PLAY_* env vars are set,
    // so CI builds stay unsigned and need no secrets.
    val playKeystoreFile = System.getenv("PLAY_KEYSTORE_FILE")
    val playKeystorePassword = System.getenv("PLAY_KEYSTORE_PASSWORD")
    val playKeyAlias = System.getenv("PLAY_KEY_ALIAS")
    val playKeyPassword = System.getenv("PLAY_KEY_PASSWORD")
    val hasPlaySigning = !playKeystoreFile.isNullOrBlank() &&
        !playKeystorePassword.isNullOrBlank() &&
        !playKeyAlias.isNullOrBlank() &&
        !playKeyPassword.isNullOrBlank()

    signingConfigs {
        if (hasPlaySigning) {
            create("release") {
                storeFile = file(playKeystoreFile!!)
                storePassword = playKeystorePassword
                keyAlias = playKeyAlias
                keyPassword = playKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasPlaySigning) {
                signingConfig = signingConfigs.getByName("release")
            }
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
        viewBinding = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Play Billing is scoped strictly to the 'play' distribution flavor.
    // The 'offline' flavor carries zero Play Services or billing dependencies.
    "playImplementation"("com.android.billingclient:billing-ktx:7.1.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
