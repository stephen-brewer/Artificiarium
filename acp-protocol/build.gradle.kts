plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    compilerOptions {
        optIn.add("com.agentclientprotocol.annotations.UnstableApi")
        freeCompilerArgs.addAll(
            "-Xwarning-level=DEPRECATION:disabled",
            "-Xwarning-level=UNNECESSARY_NOT_NULL_ASSERTION:disabled",
            "-Xwarning-level=SENSELESS_COMPARISON:disabled",
            "-Xwarning-level=USELESS_CAST:disabled",
        )
    }

    macosArm64()

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.collections.immutable)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlin.logging)
            api(libs.kotlinx.io.core)
            api(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
