// Optional consent module: Google's User Messaging Platform (UMP) shows the GDPR / US-states consent form.
// The core SDK stays free of third-party dependencies; only apps that want the form add this module.
import java.util.Properties

plugins {
    id("com.android.library")
    id("maven-publish")
    id("signing")
}

val sdkVersion: String = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }
    .getProperty("sdk.version")
group = "com.decenterads"
version = sdkVersion

android {
    namespace = "com.decenterads.sdk.consent"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        minSdk = 24
        // UMP 4 and androidx.core 1.13 need 34; without this apps would have to compile against 37 like we do
        aarMetadata {
            minCompileSdk = 34
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    publishing {
        singleVariant("release") {
            withSourcesJar()
            withJavadocJar()
        }
    }
}

dependencies {
    api(project(":sdk"))
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")
    // UMP 4.0.0 declares androidx.core 1.2.0 but calls WindowCompat.setDecorFitsSystemWindows (core 1.5+):
    // without a newer core the form never shows (NoSuchMethodError). Apps with a newer core keep theirs.
    implementation("androidx.core:core:1.13.1")
}

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "decenterads-sdk-consent"
            afterEvaluate { from(components["release"]) }
            pom {
                name.set("decenterads SDK consent module for Android")
                description.set("GDPR and US-states consent form for the decenterads SDK, built on Google's User Messaging Platform.")
                url.set("https://github.com/decenterads/decenterads-sdk-android")
                licenses {
                    license {
                        name.set("Proprietary")
                        url.set("https://github.com/decenterads/decenterads-sdk-android/blob/main/LICENSE")
                    }
                }
                developers {
                    developer {
                        id.set("decenterads")
                        name.set("decenterads")
                    }
                }
                scm {
                    url.set("https://github.com/decenterads/decenterads-sdk-android")
                    connection.set("scm:git:https://github.com/decenterads/decenterads-sdk-android.git")
                }
            }
        }
    }
    repositories {
        maven {
            name = "staging"
            url = uri(rootProject.layout.projectDirectory.dir("sdk/build/staging"))
        }
    }
}

signing {
    val key = System.getenv("SIGNING_KEY")
    if (!key.isNullOrBlank()) {
        useInMemoryPgpKeys(key, System.getenv("SIGNING_PASSWORD") ?: "")
        sign(publishing.publications["release"])
    }
}
