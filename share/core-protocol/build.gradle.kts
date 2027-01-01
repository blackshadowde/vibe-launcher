// What the devices say to each other. Plain Kotlin, without Android.
plugins {
    `java-library`
    id("org.jetbrains.kotlin.jvm")
    id("com.google.protobuf")
}

kotlin {
    jvmToolchain(17)
    explicitApi()
}

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    api("com.google.protobuf:protobuf-javalite:4.28.3")
}

protobuf {
    protoc { artifact = "com.google.protobuf:protoc:4.28.3" }
    generateProtoTasks { all().configureEach { builtins.named("java") { option("lite") } } }
}

tasks.named("compileKotlin") { dependsOn("generateProto") }
