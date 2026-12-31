plugins {
    id("blockwright.kotlin-serialization")
    `java-test-fixtures`
}

dependencies {
    implementation(project(":launcher"))
    implementation(project(":server-runner"))
    implementation(project(":protocol"))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.snakeyaml.engine)
    implementation(libs.json.schema.validator)
    implementation(libs.webp.imageio)
    // The fake client, its spawner and the stand-in agent, shared with the mcp module's tests.
    testFixturesImplementation(project(":launcher"))
    testFixturesImplementation(project(":protocol"))
    testFixturesImplementation(platform(libs.junit.bom))
    testFixturesImplementation(libs.junit.jupiter)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.websockets)
    testImplementation(libs.swagger.parser)
    testImplementation(testFixtures(project(":launcher")))
}

val benchMain = "dev.blockwright.orchestrator.bench.BenchMain"

// A multi-process timing run: gated by its own CI job, never part of `check`. The gate logic itself is unit-tested.
tasks.register<JavaExec>("bench") {
    description = "Runs the benchmark harness against perf/budgets.json and writes the report."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    val sourceSets = project.extensions.getByType<SourceSetContainer>()
    classpath = sourceSets["main"].runtimeClasspath + sourceSets["testFixtures"].runtimeClasspath
    mainClass.set(benchMain)
    val budgets = providers.gradleProperty("bench.budgets")
        .orElse(rootProject.layout.projectDirectory.file("perf/budgets.json").asFile.absolutePath)
    val reportDir = layout.buildDirectory.dir("reports/bench")
    val strict = providers.gradleProperty("bench.strict").map { it.toBoolean() }.orElse(false)
    val profile = providers.gradleProperty("bench.profile")
    argumentProviders.add(CommandLineArgumentProvider {
        buildList {
            addAll(listOf("--budgets", budgets.get(), "--report-dir", reportDir.get().asFile.absolutePath))
            if (strict.get()) add("--strict")
            profile.orNull?.let { addAll(listOf("--profile", it)) }
        }
    })
    // Real-client profiles: the agent jar, the client cache and, only by the user's explicit choice, the EULA.
    val agentJar = project(":agent").tasks.named<Jar>("jar").flatMap { it.archiveFile }
    inputs.file(agentJar)
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dblockwright.agentJar=${agentJar.get().asFile.absolutePath}") })
    providers.gradleProperty("blockwright.acceptEula").orNull?.let { systemProperty("blockwright.acceptEula", it) }
    providers.systemProperty("blockwright.it.cacheDir").orNull?.let { systemProperty("blockwright.it.cacheDir", it) }
    // A given Java home (the bundled runtime) is what the measured clients run on; the bench JVM and the Paper server
    // stay on the toolchain, since that runtime is linked without the modules the server needs.
    providers.gradleProperty("blockwright.it.javaHome").orNull?.let { systemProperty("blockwright.it.javaHome", it) }
    providers.gradleProperty("bench.artefactDir").orNull?.let { systemProperty("blockwright.bench.artefactDir", it) }
    outputs.upToDateWhen { false }
}

// The tests draw their own pictures; with a display AWT would load its X toolkit, which not every Linux has. The
// production headless switch is proven apart from this, in a child JVM that does not get the property.
tasks.named<Test>("test") {
    systemProperty("java.awt.headless", "true")
    // Tests read the published docs, so a docs-only change has to run them again.
    inputs.dir(rootProject.layout.projectDirectory.dir("docs")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(rootProject.layout.projectDirectory.file("perf/budgets.json")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootProject.layout.projectDirectory.dir("examples")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootProject.layout.projectDirectory.dir("docker/server")).withPathSensitivity(PathSensitivity.RELATIVE)
}

// The real-client integration tests need the agent jar; the run directory can be kept for diagnosis.
tasks.named<Test>("integrationTest") {
    val agentJar = project(":agent").tasks.named<Jar>("jar").flatMap { it.archiveFile }
    inputs.file(agentJar)
    inputs.dir(rootProject.layout.projectDirectory.dir("examples")).withPathSensitivity(PathSensitivity.RELATIVE)
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dblockwright.agentJar=${agentJar.get().asFile.absolutePath}") })
    providers.gradleProperty("blockwright.it.keepRunDir").orNull?.let { systemProperty("blockwright.it.keepRunDir", it) }
    systemProperty("blockwright.minecraftVersion", libs.versions.minecraft.get())
    // Sizing of OfflineIdentitiesIntegrationTest: pool limit and number of sessions.
    for (name in listOf("blockwright.it.clients", "blockwright.it.sessions")) providers.gradleProperty(name).orNull?.let { systemProperty(name, it) }
}
