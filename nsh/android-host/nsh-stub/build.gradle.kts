// Compile-time only stubs of the NSH Android runtime's host bridge (com.longbridge.nsh.*).
// The real classes ship inside NSH's runtime dex in the packaged APK; these stubs are never
// packaged into the host AAR (the host module depends on this project with compileOnly).
plugins {
    `java-library`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
