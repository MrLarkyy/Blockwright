plugins {
    id("blockwright.kotlin-serialization")
    application
}

dependencies {
    implementation(project(":protocol"))
    implementation(project(":mcp"))
    implementation(project(":orchestrator"))
    implementation(project(":launcher"))
    implementation(project(":server-runner"))
    // Ktor logs through SLF4J: without a provider every start prints three "No SLF4J providers" warnings on stderr.
    runtimeOnly(libs.slf4j.nop)
}

application {
    applicationName = "blockwright"
    mainClass = "dev.blockwright.cli.MainKt"
    // The Windows secret store reaches advapi32 through the foreign function API.
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

val agentJar = project(":agent").tasks.named<Jar>("jar").flatMap { it.archiveFile }

val repositoryLicense = rootProject.layout.projectDirectory.file("LICENSE")

// What every package carries in its root, whichever distribution it is built from.
val licenseFiles = copySpec {
    from(repositoryLicense)
    from(layout.projectDirectory.dir("src/notices"))
}

distributions {
    main {
        contents {
            with(licenseFiles)
            // Our own agent only: the Minecraft client is downloaded into the user's cache at runtime, never shipped.
            from(agentJar) {
                into("agent")
                rename { "blockwright-agent.jar" }
            }
        }
    }
}

val buildProperties = tasks.register<WriteProperties>("buildProperties") {
    destinationFile = layout.buildDirectory.file("generated/blockwright-build.properties")
    property("minecraftVersion", libs.versions.minecraft.get())
    property("version", project.version.toString())
}

tasks.processResources {
    from(buildProperties)
}

dependencies {
    testImplementation(testFixtures(project(":orchestrator")))
}

tasks.test {
    // This call replaces the convention plugin's options, so its exclusion is repeated.
    useJUnitPlatform { excludeTags("bundled", "integration") }
    dependsOn(tasks.installDist)
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    val installDir = layout.buildDirectory.dir("install/blockwright")
    // Without this a changed distribution file (a notice, a script) leaves the task up to date.
    inputs.dir(installDir)
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dblockwright.install=${installDir.get().asFile.absolutePath}") })
}

// The real-server test drives an installed script as a user would. `-Pblockwright.it.install` (relative to the root)
// points it at another installation, such as the bundled one, which has to be installed first.
tasks.named<Test>("integrationTest") {
    dependsOn(tasks.installDist)
    val root = rootProject.layout.projectDirectory
    val install = providers.gradleProperty("blockwright.it.install").map { root.dir(it).asFile.absolutePath }
        .orElse(layout.buildDirectory.dir("install/blockwright").map { it.asFile.absolutePath })
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dblockwright.install=${install.get()}") })
    systemProperty("blockwright.minecraftVersion", libs.versions.minecraft.get())
}

tasks.withType<Test>().configureEach {
    inputs.file(repositoryLicense)
    systemProperty("blockwright.license", repositoryLicense.asFile.absolutePath)
}

// The bundled distribution: the same program with its own Java runtime, for users without a Java installation. The
// Minecraft client runs on this runtime too (JavaRuntime.current()), and so does the Paper server of `run --paper`
// (which needs jdk.security.auth), so the list covers both, not only the CLI.
val runtimeModules = listOf(
    "java.se", "jdk.unsupported", "jdk.zipfs", "jdk.jfr", "jdk.management", "jdk.management.jfr",
    "jdk.naming.dns", "jdk.charsets", "jdk.localedata", "jdk.net", "jdk.security.auth",
)

val hostClassifier: String = run {
    val os = System.getProperty("os.name").lowercase().let { if (it.startsWith("windows")) "windows" else if (it.startsWith("mac")) "macos" else "linux" }
    val arch = System.getProperty("os.arch").lowercase().let {
        when (it) {
            "amd64", "x86_64" -> "x64"
            "aarch64" -> "arm64"
            else -> it
        }
    }
    "$os-$arch"
}

val toolchainHome = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
    .map { it.metadata.installationPath.asFile }

val jlinkRuntime = tasks.register<Exec>("jlinkRuntime") {
    description = "Links the Java runtime the bundled distribution carries (the JDK's own modules only)."
    val output = layout.buildDirectory.dir("jlink/runtime")
    outputs.dir(output)
    inputs.property("modules", runtimeModules)
    inputs.property("javaHome", toolchainHome.map { it.path })
    doFirst {
        val exe = if (System.getProperty("os.name").startsWith("Windows")) "jlink.exe" else "jlink"
        delete(output)
        commandLine(
            toolchainHome.get().resolve("bin/$exe").path,
            "--add-modules", runtimeModules.joinToString(","),
            "--output", output.get().asFile.path,
            "--strip-debug", "--no-header-files", "--no-man-pages", "--compress", "zip-6", "--generate-cds-archive",
        )
    }
    // The client runs with compact object headers (LaunchProfile), which need an archive of their own (classes_coh.jsa).
    doLast {
        val exe = if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java"
        val dump = ProcessBuilder(output.get().asFile.resolve("bin/$exe").path, "-XX:+UseCompactObjectHeaders", "-Xshare:dump")
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.INHERIT).start()
        check(dump.waitFor() == 0) { "dumping the compact-headers CDS archive failed" }
    }
}

// A manifest only: the start scripts of both distributions name this one jar, whose Class-Path keeps the order Gradle
// computed. Every jar spelled out under a deep install directory is past cmd's 8191-character line.
val blockwrightLauncherJar = tasks.register<Jar>("blockwrightLauncherJar") {
    archiveFileName = "blockwright-launcher.jar"
    val classPath = provider { (listOf(tasks.jar.get().archiveFileName.get()) + configurations.runtimeClasspath.get().files.map { it.name }).joinToString(" ") }
    manifest {
        attributes(
            "Main-Class" to application.mainClass,
            "Class-Path" to classPath,
        )
    }
}

tasks.startScripts {
    classpath = files(blockwrightLauncherJar)
}

distributions {
    main {
        contents {
            // The plugin may fill lib/ from the script's class path alone, so name every jar; one it adds too is kept once.
            into("lib") {
                duplicatesStrategy = DuplicatesStrategy.EXCLUDE
                from(tasks.jar)
                from(configurations.runtimeClasspath)
                from(blockwrightLauncherJar)
            }
        }
    }
    create("bundled") {
        distributionBaseName = "blockwright-bundled"
        contents {
            with(licenseFiles)
            into("lib") {
                from(tasks.jar)
                from(configurations.runtimeClasspath)
                from(blockwrightLauncherJar)
            }
            into("agent") {
                from(agentJar)
                rename { "blockwright-agent.jar" }
            }
            // bin/ comes from src/bundled/dist, which the distribution plugin adds by itself.
            into("runtime") {
                from(jlinkRuntime) {
                    // Matched against the path inside the runtime folder; an archive built on Windows must still carry the bits.
                    filesMatching(listOf("bin/*", "lib/jspawnhelper")) { permissions { unix("rwxr-xr-x") } }
                }
            }
            filesMatching("bin/blockwright") { permissions { unix("rwxr-xr-x") } }
        }
    }
}

tasks.named<AbstractArchiveTask>("bundledDistZip") {
    archiveBaseName = "blockwright"
    archiveClassifier = hostClassifier
}

tasks.named<Tar>("bundledDistTar") {
    archiveBaseName = "blockwright"
    archiveClassifier = hostClassifier
    compression = Compression.GZIP
    archiveExtension = "tar.gz"
}

val bundledTest = tasks.register<Test>("bundledTest") {
    description = "Runs the distribution tests against the bundled distribution and its own runtime."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    dependsOn("installBundledDist", "bundledDistTar")
    useJUnitPlatform()
    filter {
        includeTestsMatching("*BundledDistributionTest")
        includeTestsMatching("*DistributionContentTest")
        includeTestsMatching("*McpStdioLaunchTest")
    }
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    val installDir = layout.buildDirectory.dir("install/blockwright-bundled")
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            listOf(
                "-Dblockwright.install=${installDir.get().asFile.absolutePath}",
                "-Dblockwright.runtimeModules=${runtimeModules.joinToString(",")}",
                "-Dblockwright.bundleTar=${tasks.named<Tar>("bundledDistTar").get().archiveFile.get().asFile.absolutePath}",
            )
        },
    )
    testLogging { events(org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED, org.gradle.api.tasks.testing.logging.TestLogEvent.SKIPPED) }
}

tasks.check { dependsOn(bundledTest) }
