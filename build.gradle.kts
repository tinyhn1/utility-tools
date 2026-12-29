import java.io.File

plugins {
    java
}

sourceSets.main {
    java.setSrcDirs(listOf("src"))
}

val mindustryVersion = "v146"
val isWindows = System.getProperty("os.name").lowercase().contains("windows")
val sdkRoot: String? = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
val projectName = project.name

repositories {
    mavenCentral()
    maven("https://raw.githubusercontent.com/Zelaux/MindustryRepo/master/repository")
    maven("https://maven.xpdustry.com/mindustry")
    maven("https://maven.scijava.org/content/repositories/public/")
    maven("https://www.jitpack.io")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    compileOnly("com.github.Anuken.Mindustry:core:$mindustryVersion")
}

tasks.jar {
    archiveFileName.set("${projectName}Desktop.jar")
    from(configurations.runtimeClasspath.map { files ->
        files.map { if (it.isDirectory) it else zipTree(it) }
    })
    from(projectDir) {
        include("mod.json")
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

val jarAndroid by tasks.registering {
    dependsOn(tasks.jar)
    doLast {
        val sdk = sdkRoot?.let { File(it) }
        if (sdk == null || !sdk.exists()) {
            throw GradleException("No valid Android SDK found. Set ANDROID_HOME.")
        }
        val platformRoot = File(sdk, "platforms").listFiles()
            ?.sortedDescending()
            ?.firstOrNull { File(it, "android.jar").exists() }
            ?: throw GradleException("No android.jar found in Android SDK platforms/.")

        val classpath = configurations.compileClasspath.get().files +
            configurations.runtimeClasspath.get().files +
            File(platformRoot, "android.jar")

        val d8 = if (isWindows) "d8.bat" else "d8"
        val command = buildList {
            add(d8)
            classpath.forEach { addAll(listOf("--classpath", it.path)) }
            addAll(listOf("--min-api", "21"))
            addAll(listOf("--output", "${projectName}Android.jar"))
            add("${projectName}Desktop.jar")
        }

        val exitCode = ProcessBuilder(command)
            .directory(layout.buildDirectory.dir("libs").get().asFile)
            .inheritIO()
            .start()
            .waitFor()
        if (exitCode != 0) {
            throw GradleException("d8 failed with exit code $exitCode")
        }
    }
}

tasks.register<Jar>("deploy") {
    dependsOn(jarAndroid, tasks.jar)
    archiveFileName.set("${projectName}.jar")
    val libs = layout.buildDirectory.dir("libs")
    from(provider {
        listOf(
            zipTree(libs.get().file("${projectName}Desktop.jar")),
            zipTree(libs.get().file("${projectName}Android.jar"))
        )
    })
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
