import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    // Windows 受信アプリ（receiver）から使う
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    // Web 版の試作（web）から使う。
    // JS でのテストは Node.js と npm パッケージが要るので回さない（同じロジックを jvmTest で確かめる）
    js {
        browser {
            testTask { enabled = false }
        }
    }

    // iPad アプリ（iosApp）から framework として使う。Mac でのみビルドされる
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "HidariteShared"
            isStatic = true
        }
    }

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
