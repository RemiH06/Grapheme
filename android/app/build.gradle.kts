import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Firma de release: ruta y contraseñas en local.properties (grapheme.*), nunca en git
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.reader(Charsets.UTF_8)?.use { load(it) }
}
val releaseStoreFile: String? = localProps.getProperty("grapheme.storeFile")

android {
    namespace = "com.irofactory.grapheme"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.irofactory.grapheme"
        minSdk = 33
        targetSdk = 36
        versionCode = 3
        versionName = "0.3"
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = localProps.getProperty("grapheme.storePassword")
                keyAlias = localProps.getProperty("grapheme.keyAlias")
                keyPassword = localProps.getProperty("grapheme.keyPassword")
            }
        }
    }
    buildTypes {
        release {
            optimization {
                enable = true
            }
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

/** Copia al APK solo los archivos nombrados: en esa carpeta también vive notes.db, que es privado. */
abstract class CopyGraphData : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val sources: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        sources.forEach { it.copyTo(out.resolve(it.name), overwrite = true) }
    }
}

val copyGraphData = tasks.register<CopyGraphData>("copyGraphData") {
    sources.from(
        rootProject.file("../backend/app/data/graph_data.json"),
        rootProject.file("../backend/app/data/recognizer.json"),
        rootProject.file("../backend/app/data/strokes.json"),
    )
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyGraphData, CopyGraphData::outputDir)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    // Android trae org.json, pero en las pruebas de JVM es solo un cascarón
    testImplementation(libs.json)
}
