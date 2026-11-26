plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    compilerOptions {
        optIn.add("kotlin.experimental.ExperimentalNativeApi")
        optIn.add("kotlinx.cinterop.ExperimentalForeignApi")
    }

    macosArm64 {
        compilations.getByName("main") {
            cinterops.create("sharedPosix") {
                packageName("artificiarium.shared.utils.posix")
            }
        }
    }
    
    sourceSets {
        commonMain.dependencies {
        }
        macosMain.dependencies {
            implementation(libs.kotlinx.io.core)
        }
        macosTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}
