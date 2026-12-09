import org.jetbrains.kotlin.gradle.targets.js.ir.KotlinJsIrLink

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    js {
        // 出力ファイル名（hidarite.js）
        outputModuleName.set("hidarite")
        browser {
            testTask { enabled = false }
        }
        binaries.executable()
    }

    sourceSets {
        jsMain.dependencies {
            implementation(project(":shared"))
        }
    }
}

// Web 版を配信用にまとめる。
//
// npm パッケージは使っていないので、webpack（＝ Yarn / npm と Node.js のダウンロード）は通さない。
// gradle.properties の `kotlin.js.ir.output.granularity=whole-program` で
// Kotlin/JS の出力が 1 ファイル（hidarite.js）になるので、それと HTML / CSS をそのまま並べるだけでよい。
//
// 注意: `jsBrowserDistribution` や `build` を実行すると webpack が走り、Yarn と Node.js を取りにいく。
val webBundle = tasks.register<Sync>("webBundle") {
    group = "build"
    description = "Web 版を webpack なしで build/webBundle にまとめる"
    val link = tasks.named<KotlinJsIrLink>("compileProductionExecutableKotlinJs")
    from(link.flatMap { it.destinationDirectory }) {
        include("*.js")
    }
    from(layout.projectDirectory.dir("src/jsMain/resources"))
    into(layout.buildDirectory.dir("webBundle"))
}
