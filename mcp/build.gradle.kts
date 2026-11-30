plugins {
    id("blockwright.kotlin-serialization")
}

dependencies {
    implementation(project(":protocol"))
    implementation(libs.kotlin.sdk.server)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    testImplementation(project(":orchestrator"))
    testImplementation(project(":launcher"))
    testImplementation(libs.kotlin.sdk.client)
    testImplementation(libs.ktor.client.cio)
    testImplementation(testFixtures(project(":orchestrator")))
    testImplementation(testFixtures(project(":launcher")))
}

// The real-client integration test needs the agent jar; it never runs in `test`.
tasks.named<Test>("integrationTest") {
    val agentJar = project(":agent").tasks.named<Jar>("jar").flatMap { it.archiveFile }
    inputs.file(agentJar)
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dblockwright.agentJar=${agentJar.get().asFile.absolutePath}") })
    systemProperty("blockwright.minecraftVersion", libs.versions.minecraft.get())
}
