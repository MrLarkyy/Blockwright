plugins {
    id("blockwright.kotlin-module")
    alias(libs.plugins.fabric.loom)
}

// On ARM64 Loom makes Maven Central the only source of org.lwjgl, which lacks Mojang's own `-mojang-` versions; it
// leaves the group alone when a repository of this name already exists, so those come from Loom's Mojang repository.
repositories {
    maven {
        name = "MavenCentralLWJGL"
        url = uri("https://repo.maven.apache.org/maven2/")
        content { includeGroup("org.lwjgl") }
    }
}

// 26.x ships with Mojang's names: Loom compiles against the client in its Gradle cache, nothing is remapped and
// nothing from the client ends up in the agent jar (AgentJarContentTest).
dependencies {
    minecraft("com.mojang:minecraft:${libs.versions.minecraft.get()}")
    implementation(project(":protocol"))
    implementation(libs.fabric.loader)
    implementation(libs.fabric.language.kotlin)
    include(libs.fabric.language.kotlin)
    // Fabric Language Kotlin bundles kotlinx.serialization 1.11; the jar-in-jar copy at the catalog version is
    // the higher one, which the loader prefers (AgentJarContentTest, the control integration test).
    include(project(":protocol"))
    include(libs.kotlinx.serialization.core.jvm)
    include(libs.kotlinx.serialization.json.jvm)
}

tasks.processResources {
    val properties = mapOf("version" to project.version.toString(), "minecraft" to libs.versions.minecraft.get())
    inputs.properties(properties)
    filesMatching("fabric.mod.json") { expand(properties) }
}

tasks.test {
    val agentJar = tasks.named<Jar>("jar").flatMap { it.archiveFile }
    inputs.file(agentJar)
    systemProperty("blockwright.minecraftVersion", libs.versions.minecraft.get())
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dblockwright.agentJar=${agentJar.get().asFile.absolutePath}") })
}
