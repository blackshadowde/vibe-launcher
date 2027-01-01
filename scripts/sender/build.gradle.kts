// A device that sends, for the trial on the virtual phone. It isn't part of the app.
plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

kotlin { jvmToolchain(17) }

application { mainClass.set("SenderKt") }

dependencies { implementation(project(":core-protocol")) }
