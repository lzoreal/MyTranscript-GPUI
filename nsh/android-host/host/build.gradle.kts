plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.myt.nshhost"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    compileOnly(project(":nsh-stub"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlin:kotlin-stdlib:2.2.10")
}

// Kotlin code packaged into an AAR does not carry kotlin-stdlib. NSH packages do not resolve
// Maven dependencies, so the stdlib jar is exported next to the AAR and listed as a second
// local library in nsh/nsh.json.
val stdlibBundle: Configuration by configurations.creating

dependencies {
    stdlibBundle("org.jetbrains.kotlin:kotlin-stdlib:2.2.10")
}

val prebuiltDir = rootProject.layout.projectDirectory.dir("prebuilt")

tasks.register<Copy>("exportPrebuilt") {
    dependsOn("assembleRelease")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(layout.buildDirectory.file("outputs/aar/host-release.aar")) {
        rename { "nsh-android-host.aar" }
    }
    from(stdlibBundle) {
        include("kotlin-stdlib-*.jar")
        rename { "kotlin-stdlib.jar" }
    }
    into(prebuiltDir)
}
