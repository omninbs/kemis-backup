plugins {
    // Applies the correct Loom variant for the active Minecraft version.
    id("dev.kikugie.loom-back-compat")
}

// DO NOT set group = ...! Loom/Stonecutter manage coordinates.
val modId: String = sc.properties["mod.id"]
val modName: String = sc.properties["mod.name"]
val modVersion: String = sc.properties["mod.version"]
val modMcCompat: String = sc.properties["mod.mc_compat"]
val fabricLoader: String = sc.properties["deps.fabric_loader"]
val fabricApi: String = sc.properties["deps.fabric_api"]

val modFullVersion = "$modVersion+${sc.current.version}"
version = modFullVersion
base.archivesName = "kemis-backup"

val requiredJava: JavaVersion = when {
    sc.current.parsed >= "26.1" -> JavaVersion.VERSION_25
    sc.current.parsed >= "1.20.5" -> JavaVersion.VERSION_21
    sc.current.parsed >= "1.18" -> JavaVersion.VERSION_17
    sc.current.parsed >= "1.17" -> JavaVersion.VERSION_16
    else -> JavaVersion.VERSION_1_8
}

repositories {
    mavenCentral()
}

dependencies {
    minecraft("com.mojang:minecraft:${sc.current.version}")
    // Applies Mojang Mappings, including on the obfuscated (pre-26.1) versions.
    loomx.applyMojangMappings()

    modImplementation("net.fabricmc:fabric-loader:$fabricLoader")
    modImplementation("net.fabricmc.fabric-api:fabric-api:$fabricApi")

    implementation("org.apache.commons:commons-compress:1.28.0")
    implementation("commons-io:commons-io:2.20.0")
    implementation("blue.endless:jankson:1.2.0")
    include("org.apache.commons:commons-compress:1.28.0")
    include("commons-io:commons-io:2.20.0")
    include("blue.endless:jankson:1.2.0")
}

loom {
    runConfigs.all {
        runDir = "../../run" // Share the run directory between versions.
    }
}

java {
    withSourcesJar()
    targetCompatibility = requiredJava
    sourceCompatibility = requiredJava

    toolchain {
        vendor = JvmVendorSpec.ADOPTIUM
        languageVersion = JavaLanguageVersion.of(requiredJava.majorVersion)
    }
}

tasks {
    processResources {
        val props = mapOf(
            "id" to modId,
            "name" to modName,
            "version" to modFullVersion,
            "minecraft" to modMcCompat,
            "java" to requiredJava.majorVersion.toString(),
        )
        props.forEach { (k, v) -> inputs.property(k, v) }
        filesMatching("fabric.mod.json") { expand(props) }

        val mixinJava = "JAVA_${requiredJava.majorVersion}"
        inputs.property("java", mixinJava)
        filesMatching("*.mixins.json") { expand("java" to mixinJava) }
    }
}
