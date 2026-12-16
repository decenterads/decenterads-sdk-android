// decenterads Android SDK: no third-party dependencies, so it never conflicts with the host app's libraries.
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
    namespace = "com.decenterads.sdk"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // Android 7.0+: WebView with modern TLS, ~99% of active devices
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "SDK_VERSION", "\"$sdkVersion\"")
        aarMetadata {
            minCompileSdk = 24
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
            withJavadocJar()
        }
    }
}

dependencies {
    testImplementation("org.json:json:20240303")
    testImplementation("junit:junit:4.13.2")
}

// Maven: com.decenterads:decenterads-sdk:<version>. `./gradlew :sdk:publishReleasePublicationToStagingRepository`
// writes a signed Maven layout to build/staging; `:sdk:centralBundle` zips it for the Maven Central Portal.
publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "decenterads-sdk"
            afterEvaluate { from(components["release"]) }
            pom {
                name.set("decenterads SDK for Android")
                description.set("Banner, interstitial, video, rewarded, audio and native ads with OpenRTB demand. No third-party dependencies.")
                url.set("https://github.com/decenterads/decenterads-sdk-android")
                licenses {
                    license {
                        name.set("MIT")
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
            url = uri(layout.buildDirectory.dir("staging"))
        }
    }
}

// Signs only when a key is given (CI secrets SIGNING_KEY / SIGNING_PASSWORD); local and JitPack builds stay unsigned.
signing {
    val key = System.getenv("SIGNING_KEY")
    if (!key.isNullOrBlank()) {
        useInMemoryPgpKeys(key, System.getenv("SIGNING_PASSWORD") ?: "")
        sign(publishing.publications["release"])
    }
}

tasks.register<Zip>("centralBundle") {
    description = "Zips the staging repository for upload to the Maven Central Portal."
    dependsOn("publishReleasePublicationToStagingRepository", ":consent:publishReleasePublicationToStagingRepository")
    from(layout.buildDirectory.dir("staging"))
    exclude("**/maven-metadata*")
    archiveFileName.set("central-bundle-$sdkVersion.zip")
    destinationDirectory.set(layout.buildDirectory.dir("central"))
}
