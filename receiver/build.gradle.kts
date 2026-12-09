import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

// Web 版のタスクを参照するので、先に :web を評価しておく
evaluationDependsOn(":web")

dependencies {
    implementation(project(":shared"))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.websockets)
    implementation(libs.jna.platform)
    implementation(libs.qrcodegen)
    testImplementation(kotlin("test"))
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

application {
    mainClass.set("net.reiga7953.hidarite.receiver.MainKt")
}

// Web 版（:web の webBundle）を build/webResources/web に集め、受信アプリから配信する。
// テストでは使わないので processResources にはつながず、run と fatJar だけで使う
val webBundle = project(":web").tasks.named("webBundle")
val webResourcesRoot = layout.buildDirectory.dir("webResources")
val webResources = tasks.register<Sync>("webResources") {
    from(webBundle)
    into(webResourcesRoot.map { it.dir("web") })
}

tasks.named<JavaExec>("run") {
    dependsOn(webResources)
    classpath(webResourcesRoot)
}

tasks.test {
    useJUnitPlatform()
}

// 依存込みの jar。Windows 側にコピーして `java -jar` で起動する
tasks.register<Jar>("fatJar") {
    group = "build"
    description = "依存ライブラリと Web 版をまとめた実行用 jar を作る"
    archiveClassifier.set("all")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes["Main-Class"] = application.mainClass.get()
    }
    from(sourceSets.main.get().output)
    dependsOn(webResources)
    from(webResourcesRoot)
    dependsOn(configurations.runtimeClasspath)
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith(".jar") }
            .map { zipTree(it) }
    })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "module-info.class", "META-INF/versions/*/module-info.class")
}
