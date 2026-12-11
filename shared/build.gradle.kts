import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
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
        commonMain.dependencies {
            // プロファイル（ボタンなどの割り当て）を PC と iPad でやりとりし、PC に保存するのに使う。
            // 割り当ての型がシリアライズ用の型を継いでいるので、使う側（web・receiver）からも見えるよう api にする
            api(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
