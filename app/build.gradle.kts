import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/**
 * Release signing, fail-closed.
 *
 * A release artifact is signed only with a real release key, supplied through
 * `keystore/keystore.properties` at the repository root (storeFile, storePassword,
 * keyAlias, keyPassword) or, for a CI checkout, through the environment:
 *
 *   CORADIAN_KEYSTORE_FILE, CORADIAN_KEYSTORE_PASSWORD, CORADIAN_KEY_ALIAS,
 *   CORADIAN_KEY_PASSWORD
 *
 * The file is never committed. With none of the values set, a task that writes a
 * release artifact stops here instead of writing one unsigned: an artifact that
 * cannot install over the app must not look shippable. The debug key is never
 * used as a fallback, because an APK signed with it would install over nobody's
 * app.
 *
 * A builder that signs the artifact with its own key asks for an unsigned
 * artifact explicitly with `-Pcoradian.unsignedRelease=true`. The flag is the
 * only way a release build runs without signing material; nothing infers it.
 * Code checks (unit tests, lint, dependency reports) never need the key.
 */
val keystorePropertiesFile = rootProject.file("keystore/keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

fun signingValue(propertyKey: String, environmentKey: String): String? =
    keystoreProperties.getProperty(propertyKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(environmentKey)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("storeFile", "CORADIAN_KEYSTORE_FILE")
val releaseStorePassword = signingValue("storePassword", "CORADIAN_KEYSTORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "CORADIAN_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "CORADIAN_KEY_PASSWORD")

val missingReleaseSigning = buildList {
    if (releaseStoreFile == null) add("storeFile (CORADIAN_KEYSTORE_FILE)")
    if (releaseStorePassword == null) add("storePassword (CORADIAN_KEYSTORE_PASSWORD)")
    if (releaseKeyAlias == null) add("keyAlias (CORADIAN_KEY_ALIAS)")
    if (releaseKeyPassword == null) add("keyPassword (CORADIAN_KEY_PASSWORD)")
    if (isEmpty() && releaseStoreFile != null && !rootProject.file(releaseStoreFile).isFile) {
        add("the keystore file at $releaseStoreFile")
    }
}
val hasReleaseKeystore = missingReleaseSigning.isEmpty()

fun taskNeedsReleaseSignature(request: String): Boolean {
    val task = request.substringAfterLast(':').lowercase()
    val codeCheck = task.startsWith("lint") || task.startsWith("test") ||
        task.startsWith("connected") || task.startsWith("dependencies") ||
        task.startsWith("dependency") || task == "tasks" || task == "help"
    if (codeCheck) return false
    return task.contains("release") || task in setOf(
        "assemble", "bundle", "build", "install", "publish", "package", "sign"
    )
}

val unsignedReleaseRequested =
    providers.gradleProperty("coradian.unsignedRelease").orNull?.equals("true", ignoreCase = true) == true

if (!hasReleaseKeystore && !unsignedReleaseRequested &&
    gradle.startParameter.taskNames.any { taskNeedsReleaseSignature(it) }
) {
    throw GradleException(
        "Release signing is not configured (missing: ${missingReleaseSigning.joinToString(", ")}). " +
            "Put storeFile, storePassword, keyAlias and keyPassword in " +
            "keystore/keystore.properties, or set CORADIAN_KEYSTORE_FILE, " +
            "CORADIAN_KEYSTORE_PASSWORD, CORADIAN_KEY_ALIAS and " +
            "CORADIAN_KEY_PASSWORD. A release build is not produced unsigned, and " +
            "never with the debug key; a builder that signs the artifact with its " +
            "own key passes -Pcoradian.unsignedRelease=true."
    )
}

android {
    namespace = "com.corejbh.coradian"
    compileSdk = 36
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.corejbh.coradian"
        minSdk = 26
        targetSdk = 36
        versionCode = 17
        versionName = "1.1.15"
        manifestPlaceholders["appLabel"] = "@string/app_name"

        // llama.cpp and whisper.cpp are built from the sources in
        // app/src/main/cpp for arm64 only. Both engines are C++ compiled into
        // one .so each; the APK carries no second ABI because a model that runs
        // on a phone this app targets is an arm64 model.
        ndk {
            abiFilters += "arm64-v8a"
        }

        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared")
                cppFlags += "-O3"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // Dependencies metadata is stripped from the artifacts: it would otherwise be
    // stamped with the build machine's paths and identity, which is exactly what
    // makes a reproducible build differ.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                // minSdk 26 verifies APK Signature Scheme v2; an extra JAR
                // signature would add a second, weaker digest over the same files.
                enableV1Signing = false
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // The release as it would ship, to try on a phone before it does. It has its own
        // application id, so it installs beside the real app and never touches its notes,
        // and the debug key is enough because it can update nobody's app.
        create("preview") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
            signingConfig = signingConfigs.getByName("debug")
            manifestPlaceholders["appLabel"] = "Coradian 시험판"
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

    packaging {
        jniLibs {
            // The .so files are used uncompressed and directly from the APK;
            // a page of a model file is never extracted to storage.
            useLegacyPackaging = false
        }
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/DEPENDENCIES",
                "META-INF/*.kotlin_module"
            )
        }
    }

    lint {
        abortOnError = true
        // Release lint is covered by the full :app:lintDebug run (same sources,
        // same checks); a second lintVital pass only doubles a slow build on the
        // 4 GB build host.
        checkReleaseBuilds = false
        warningsAsErrors = false
        disable += setOf(
            // The native sources are third-party C/C++ and are not part of lint's
            // Java/Kotlin analysis; the wrapper has no JNI lint to run.
            "AndroidGradlePluginVersion"
        )
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    // The document reader uses the org.xmlpull API, which Android supplies at
    // runtime; kxml2 supplies the same interface to JVM unit tests.
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    // org.json is part of Android at runtime; the JVM tests need a real
    // implementation instead of the stubbed android.jar one.
    testImplementation("org.json:json:20240303")
}
