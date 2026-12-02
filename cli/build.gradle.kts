plugins {
    id("blockwright.kotlin-serialization")
    application
}

dependencies {
    implementation(project(":protocol"))
    implementation(project(":mcp"))
    implementation(project(":orchestrator"))
    implementation(project(":launcher"))
}

application {
    applicationName = "blockwright"
    mainClass = "dev.blockwright.cli.MainKt"
    // The Windows secret store reaches advapi32 through the foreign function API.
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

val agentJar = project(":agent").tasks.named<Jar>("jar").flatMap { it.archiveFile }

distributions {
    main {
        contents {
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
    dependsOn(tasks.installDist)
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    val installDir = layout.buildDirectory.dir("install/blockwright")
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dblockwright.install=${installDir.get().asFile.absolutePath}") })
}
