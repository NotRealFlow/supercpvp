plugins {
    java
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24"
    id("com.gradleup.shadow") version "9.0.0-beta10"
}

group = "com.ultimatecpvp"
val isAlphaBuild = false
val paperVersion = "1.1.1.1"
val modVersion = "1.0.0.0"
val alphaJarSuffix = if (isAlphaBuild) "-alpha" else ""
version = modVersion

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile>().configureEach {
    sourceCompatibility = "21"
    targetCompatibility = "21"
}

listOf("compileClasspath", "testCompileClasspath", "testRuntimeClasspath").forEach { cfgName ->
    configurations.named(cfgName) {
        attributes.attribute(org.gradle.api.attributes.java.TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 25)
    }
}

val modStubs = sourceSets.create("modStubs") {
    java.srcDir("src/modStubs/java")
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    paperweight.paperDevBundle("26.3.build.248-stable")
    compileOnly(modStubs.output)
    testCompileOnly(modStubs.output)
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    maxHeapSize = "128m"
    jvmArgs("-XX:+UseSerialGC", "-Xms64m")
    testLogging {
        events("passed", "skipped", "failed")
    }
}

fun buildUniversalMixinsJson(): String {
    val entries = listOf(
        "\"CommandsMixin\"",
        "\"MinecraftServerMixin\"",
        "\"PlayerListMixin\"",
        "\"ServerGamePacketListenerMixin\"",
        "\"ServerGamePacketListenerPunchMixin\"",
        "\"ServerGamePacketListenerSwingMixin\"",
        "\"ModCombatCoreMixin\"",
        "\"ModCombatMixin\"",
        "\"EndCrystalMixin\"",
        "\"ServerPlayerMixin\"",
        "\"ServerExplosionMixin\"",
        "\"ServerPlayerGameModeMixin\""
    )
    return """
        {
          "required": false,
          "minVersion": "0.8",
          "package": "com.ultimatecpvp.mod.mixin",
          "plugin": "com.ultimatecpvp.mod.mixin.SuperCpvpMixinPlugin",
          "compatibilityLevel": "JAVA_21",
          "mixins": [
            ${entries.joinToString(",\n            ")}
          ],
          "injectors": {
            "defaultRequire": 0
          }
        }
    """.trimIndent()
}

fun CopySpec.includeUniversalModClasses(loaderSubpkg: String) {
    include("com/ultimatecpvp/mod/*.class")
    include("com/ultimatecpvp/mod/mixin/*.class")
    include("com/ultimatecpvp/mod/$loaderSubpkg/**")
    include("com/ultimatecpvp/nms/FakeConnection*.class")
    include("com/ultimatecpvp/nms/FakePacketListener*.class")
    include("com/ultimatecpvp/bot/BotSettings*.class")
    include("com/ultimatecpvp/bot/Tier*.class")
    include("com/ultimatecpvp/bot/brain/HumanizedTimer*.class")
    include("com/ultimatecpvp/bot/brain/StuckDetector*.class")
    include("com/ultimatecpvp/drill/DrillType*.class")
    include("com/ultimatecpvp/fight/CombatStats*.class")
    include("com/ultimatecpvp/fight/FightTracker*.class")
    include("com/ultimatecpvp/fight/LowItemMonitor*.class")
    include("com/ultimatecpvp/stats/PlayerProfile*.class")
    include("com/ultimatecpvp/update/ModrinthUpdateCore*.class")
}

// 1. Universal Paper / Purpur / Spigot Plugin JAR (26.2 and 26.3 only)
val jarPaper = tasks.register<Jar>("jarPaper") {
    group = "releases"
    description = "Builds Paper plugin JAR supporting MC 26.2 and 26.3 only"
    destinationDirectory.set(layout.buildDirectory.dir("releases/paper"))
    archiveFileName.set("SuperCpvpPractice-Paper-v${paperVersion}${alphaJarSuffix}.jar")
    manifest {
        attributes("Paperweight-Mappings-Namespace" to "mojang")
    }
    from(sourceSets.main.get().output) {
        exclude("plugin.yml")
        exclude("com/ultimatecpvp/mod/**")
    }
    doFirst {
        val genDir = layout.buildDirectory.dir("generated-meta/paper-universal").get().asFile
        genDir.deleteRecursively()
        genDir.mkdirs()
        val basePluginYml = file("src/main/resources/plugin.yml").readText()
        val patched = basePluginYml
            .replace(Regex("version:\\s*'[^']*'"), "version: '${paperVersion}'")
            .replace(Regex("api-version:\\s*'[^']*'"), "api-version: '26.2'")
        File(genDir, "plugin.yml").writeText(patched)
    }
    from(layout.buildDirectory.dir("generated-meta/paper-universal"))
}

// 2. Universal Fabric Mod JAR (native unobfuscated Mojang mappings across 26.1.x and 26.x)
val jarFabric = tasks.register<Jar>("jarFabric") {
    group = "releases"
    description = "Builds universal Fabric mod JAR supporting MC 26.1.x and 26.x"
    destinationDirectory.set(layout.buildDirectory.dir("releases/fabric"))
    archiveFileName.set("SuperCpvpPractice-Fabric-v${modVersion}${alphaJarSuffix}.jar")
    from(sourceSets.main.get().output) {
        includeUniversalModClasses("fabric")
    }
    doFirst {
        val genDir = layout.buildDirectory.dir("generated-meta/fabric-universal").get().asFile
        genDir.deleteRecursively()
        genDir.mkdirs()
        File(genDir, "supercpvp.mixins.json").writeText(buildUniversalMixinsJson())

        val fabricJson = """
            {
              "schemaVersion": 1,
              "id": "supercpvp",
              "version": "${modVersion}",
              "name": "Super CPVP Practice",
              "description": "Competitive Crystal PvP practice bots (Beginner to Hacker & Custom Bot), 1vX Multi-Bot arena, 7 customizable drills, FFA sandbox, and GUI kit editor for Minecraft 26.1.x and 26.x.",
              "authors": ["NotRealFlow"],
              "contact": {
                "homepage": "https://modrinth.com/plugin/super-cpvp-practice"
              },
              "license": "All-Rights-Reserved",
              "environment": "*",
              "entrypoints": {
                "main": [
                  "com.ultimatecpvp.mod.fabric.UltimateCpvpFabricMod"
                ]
              },
              "mixins": [
                "supercpvp.mixins.json"
              ],
              "depends": {
                "fabricloader": ">=0.16.0",
                "minecraft": ">=26.1 <27.0",
                "java": ">=25"
              },
              "suggests": {
                "fabric-api": "*"
              }
            }
        """.trimIndent()
        File(genDir, "fabric.mod.json").writeText(fabricJson)
    }
    from(layout.buildDirectory.dir("generated-meta/fabric-universal"))
}

// 3. Universal NeoForge Mod JAR (native Mojang across 26.1.x and 26.x)
val jarNeoForge = tasks.register<Jar>("jarNeoForge") {
    group = "releases"
    description = "Builds universal NeoForge mod JAR supporting MC 26.1.x and 26.x"
    destinationDirectory.set(layout.buildDirectory.dir("releases/neoforge"))
    archiveFileName.set("SuperCpvpPractice-NeoForge-v${modVersion}${alphaJarSuffix}.jar")
    from(sourceSets.main.get().output) {
        includeUniversalModClasses("neoforge")
    }
    doFirst {
        val genRoot = layout.buildDirectory.dir("generated-meta/neoforge-universal").get().asFile
        genRoot.deleteRecursively()
        val metaInf = File(genRoot, "META-INF")
        metaInf.mkdirs()
        File(genRoot, "supercpvp.mixins.json").writeText(buildUniversalMixinsJson())

        val neoforgeToml = """
            modLoader="javafml"
            loaderVersion="[1,)"
            license="All Rights Reserved"

            [[mods]]
            modId="supercpvp"
            version="${modVersion}"
            displayName="Super CPVP Practice"
            displayURL="https://modrinth.com/plugin/super-cpvp-practice"
            authors="NotRealFlow"
            description='''
            Competitive Crystal PvP practice bots (Beginner to Hacker & Custom Bot), 1vX Multi-Bot arena, 7 customizable drills, FFA sandbox, and GUI kit editor for Minecraft 26.1.x and 26.x.
            '''

            [[mixins]]
            config="supercpvp.mixins.json"

            [[dependencies.supercpvp]]
            modId="neoforge"
            type="required"
            versionRange="[26.1.0-alpha,)"
            ordering="NONE"
            side="BOTH"

            [[dependencies.supercpvp]]
            modId="minecraft"
            type="required"
            versionRange="[26.1,27.0)"
            ordering="NONE"
            side="BOTH"
        """.trimIndent()
        File(metaInf, "neoforge.mods.toml").writeText(neoforgeToml)
    }
    from(layout.buildDirectory.dir("generated-meta/neoforge-universal"))
}

// 4. Universal Forge Mod JAR (native Mojang across 26.1.x and 26.x)
val jarForge = tasks.register<Jar>("jarForge") {
    group = "releases"
    description = "Builds universal Forge mod JAR supporting MC 26.1.x and 26.x"
    destinationDirectory.set(layout.buildDirectory.dir("releases/forge"))
    archiveFileName.set("SuperCpvpPractice-Forge-v${modVersion}${alphaJarSuffix}.jar")
    manifest {
        attributes("MixinConfigs" to "supercpvp.mixins.json")
    }
    from(sourceSets.main.get().output) {
        includeUniversalModClasses("forge")
    }
    doFirst {
        val genRoot = layout.buildDirectory.dir("generated-meta/forge-universal").get().asFile
        genRoot.deleteRecursively()
        val metaInf = File(genRoot, "META-INF")
        metaInf.mkdirs()
        File(genRoot, "supercpvp.mixins.json").writeText(buildUniversalMixinsJson())

        val forgeToml = """
            modLoader="javafml"
            loaderVersion="[62,)"
            license="All Rights Reserved"

            [[mods]]
            modId="supercpvp"
            version="${modVersion}"
            displayName="Super CPVP Practice"
            displayURL="https://modrinth.com/plugin/super-cpvp-practice"
            authors="NotRealFlow"
            description='''
            Competitive Crystal PvP practice bots (Beginner to Hacker & Custom Bot), 1vX Multi-Bot arena, 7 customizable drills, FFA sandbox, and GUI kit editor for Minecraft 26.1.x and 26.x.
            '''

            [[dependencies.supercpvp]]
            modId="forge"
            mandatory=true
            versionRange="[62,)"
            ordering="NONE"
            side="BOTH"

            [[dependencies.supercpvp]]
            modId="minecraft"
            mandatory=true
            versionRange="[26.1,27.0)"
            ordering="NONE"
            side="BOTH"
        """.trimIndent()
        File(metaInf, "mods.toml").writeText(forgeToml)
        val packMcmeta = """{"pack":{"description":"Super CPVP Practice resources","min_format":84,"max_format":200}}"""
        File(genRoot, "pack.mcmeta").writeText(packMcmeta)
    }
    from(layout.buildDirectory.dir("generated-meta/forge-universal"))
}

val buildAllReleases = tasks.register("buildAllReleases") {
    group = "releases"
    description = "Builds all 4 universal release JARs (Paper, Fabric, NeoForge, Forge) covering MC 26.1.x and 26.x"
    dependsOn(jarPaper, jarFabric, jarNeoForge, jarForge)
}

tasks.named("jar") {
    finalizedBy(buildAllReleases)
}
