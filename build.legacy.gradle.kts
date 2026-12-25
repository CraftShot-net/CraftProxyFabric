import groovy.json.JsonSlurper
import kotlinx.coroutines.runBlocking
import net.fabricmc.tinyremapper.OutputConsumerPath
import net.fabricmc.tinyremapper.TinyRemapper
import xyz.wagyourtail.jvmdg.gradle.task.DowngradeJar
import xyz.wagyourtail.jvmdg.gradle.task.ShadeJar
import xyz.wagyourtail.unimined.api.runs.RunConfig
import java.nio.file.Files

// Minecraft 1.8.9 with Forge. The shared code in src/main is written against the 1.20.1 API here; its
// Minecraft imports are redirected to the adapters in src/legacy, which only this version compiles.
plugins {
	id("mod-platform")
	// Only here, not in stonecutter.gradle.kts: Unimined contains other versions of some Fabric Loom classes.
	alias(libs.plugins.unimined)
	alias(libs.plugins.jvmdowngrader)
}

stonecutter {
	replacements.string(current.parsed >= "1.21.11") {
		replace("ResourceLocation", "Identifier")
	}
	replacements.string(current.parsed < "1.13") {
		replace("net.minecraft.", "net.craftproxy.mod.legacy.mc.")
	}
	replacements.string(current.parsed < "1.13") {
		replace("com.mojang.blaze3d.", "net.craftproxy.mod.legacy.blaze3d.")
	}
	// LWJGL 2 has other microphone functions, JNA 3 no load(), Gson 2.2 no parseString().
	for (name in listOf("ALC10", "ALC11", "ALUtil")) replacements.string(current.parsed < "1.13") {
		replace("org.lwjgl.openal.$name;", "net.craftproxy.mod.legacy.openal.$name;")
	}
	replacements.string(current.parsed < "1.13") {
		replace("Native.load(", "net.craftproxy.mod.legacy.LegacyNative.load(")
	}
	replacements.string(current.parsed < "1.13") {
		replace("JsonParser.parseString(", "new JsonParser().parse(")
	}
	// Java 8 has no HTTP client with PATCH and websockets.
	replacements.string(current.parsed < "1.13") {
		replace("java.net.http.", "net.craftproxy.mod.legacy.http.")
	}
}

platform {
	loader = "forge"
	dependencies {
		required("minecraft") { forgeLikeVersionRange = prop("deps.minecraft_range") }
	}
}

sourceSets.main {
	java.srcDir(rootProject.file("src/legacy/java"))
	resources.srcDir(rootProject.file("src/legacy/resources"))
	// Needs mixins, the modern renderer or a newer JNA. src/legacy has PlayerCosmetics and its own WardrobePreviewWidget and TaskbarIcon instead.
	val unsupported = listOf("client/mixin/", "client/cosmetics/", "client/gui/WardrobePreviewWidget.java", "client/utils/TaskbarIcon.java")
	val legacy = rootProject.file("src/legacy").path
	java.exclude { file -> !file.file.path.startsWith(legacy) && unsupported.any { file.path.startsWith("net/craftproxy/mod/$it") } }
}

repositories {
	maven("https://maven.wagyourtail.xyz/releases") { name = "WagYourTail" }
	mavenCentral()
	strictMaven("https://pkgs.dev.azure.com/djtheredstoner/DevAuth/_packaging/public/maven/v1", "me.djtheredstoner") { name = "DevAuth" }
}

unimined.minecraft {
	version(prop("deps.minecraft"))
	defaultRemapJar = false
	mappings {
		searge()
		mcp("stable", "22-1.8.9")
	}
	minecraftForge { loader(prop("deps.forge")) }
	runs {
		config("client") {
			javaVersion = JavaVersion.VERSION_1_8
			workingDir = file(providers.gradleProperty("dev.runDir").getOrElse("run"))
			// The game needs Java 8 classes: run the converted jar instead of the compiled classes.
			val jar = tasks.named<ShadeJar>("shadeDowngradedApi").flatMap { it.archiveFile }
			classpath = files(jar) + (classpath - sourceSets.main.get().output)
			// Extra game arguments, e.g. -Pdev.args="--username Guest".
			providers.gradleProperty("dev.args").orNull?.let { args(it.split(" ")) }
			// Log in with a real Microsoft account through DevAuth (see README).
			systemProperty("fml.coreMods.load", "me.djtheredstoner.devauth.forge.legacy.DevAuthLoadingPlugin")
			systemProperty("devauth.enabled", providers.gradleProperty("dev.auth").getOrElse("true"))
			systemProperty("devauth.account", providers.gradleProperty("dev.account").getOrElse("main"))
			// Endpoint overrides for local development, same as in build.fabric.gradle.kts.
			listOf(
				"craftproxy.backend.url",
				"craftproxy.website.url",
				"craftshot.url",
				"craftproxy.mojang.session.url",
				"craftproxy.mojang.profile.url",
				"craftproxy.tunnel.host",
				"craftproxy.discord.url",
				"craftproxy.discord.rpc.url",
			).forEach { key -> providers.gradleProperty(key).orNull?.let { systemProperty(key, it) } }
		}
	}
}

val bundled: Configuration by configurations.creating
configurations.implementation { extendsFrom(bundled) }

dependencies {
	// Opus for voice calls, pure Java (no natives); its classes are part of the mod jar.
	bundled("io.github.jaredmdobson:concentus:1.0.2")
	runtimeOnly("me.djtheredstoner:DevAuth-forge-legacy:${prop("deps.devauth")}")
}

tasks.withType<JavaCompile>().configureEach { options.encoding = "UTF-8" }

tasks.processResources {
	// Minecraft reads the names of the key bindings from its own language files.
	val languages = rootProject.file("src/main/resources/assets/craftproxy/lang")
	inputs.dir(languages)
	doLast {
		mapOf("en_us" to "en_US", "de_de" to "de_DE").forEach { (json, lang) ->
			@Suppress("UNCHECKED_CAST")
			val entries = JsonSlurper().parse(languages.resolve("$json.json")) as Map<String, String>
			destinationDir.resolve("assets/craftproxy/lang/$lang.lang")
				.writeText(entries.filterKeys { it.startsWith("key.") }.map { (k, v) -> "$k=$v" }.joinToString("\n"))
		}
	}
}

// jar -> Java 8 bytecode -> used parts of the newer Java API added -> searge names for the game
tasks.jar {
	archiveClassifier = "dev"
	from({ bundled.map { zipTree(it) } }) { exclude("META-INF/**") }
}
val downgrade = tasks.named<DowngradeJar>("downgradeJar") {
	inputFile = tasks.jar.flatMap { it.archiveFile }
	archiveClassifier = "dev-java8"
}
val shade = tasks.named<ShadeJar>("shadeDowngradedApi") {
	inputFile = downgrade.flatMap { it.archiveFile }
	archiveClassifier = "dev-java8-shaded"
}
// Unimined's own remapJar does not work next to Fabric Loom, which brings a newer tiny-remapper.
val searge = tasks.register("remapToSearge") {
	val input = shade.flatMap { it.archiveFile }
	val output = layout.buildDirectory.file("searge/mod.jar")
	val libraries = sourceSets.main.get().compileClasspath
	inputs.file(input)
	inputs.files(libraries)
	outputs.file(output)
	doLast {
		val mappings = unimined.minecrafts.getValue(sourceSets.main.get()).mappings
		val names = runBlocking { mappings.getTRMappings(mappings.checkedNs("mcp") to mappings.checkedNs("searge"), false) }
		val target = output.get().asFile.toPath()
		Files.deleteIfExists(target)
		val remapper = TinyRemapper.newRemapper().withMappings(names).skipLocalVariableMapping(true).ignoreConflicts(true).build()
		try {
			val source = input.get().asFile.toPath()
			remapper.readClassPath(*libraries.files.filter { it.exists() }.map { it.toPath() }.toTypedArray())
			remapper.readInputs(source)
			OutputConsumerPath.Builder(target).build().use {
				it.addNonClassFiles(source)
				remapper.apply(it)
			}
		} finally {
			remapper.finish()
		}
	}
	notCompatibleWithConfigurationCache("Unimined")
}
tasks.register<Jar>("reobfJar") {
	group = "build"
	from(zipTree(searge.map { it.outputs.files.singleFile })) { exclude("META-INF/MANIFEST.MF") }
}
tasks.assemble { dependsOn("reobfJar") }

// Unimined and JvmDowngrader do not support the configuration cache; other versions keep using it.
tasks.withType<RunConfig>().configureEach { notCompatibleWithConfigurationCache("Unimined") }
tasks.withType<DowngradeJar>().configureEach { notCompatibleWithConfigurationCache("JvmDowngrader") }
tasks.withType<ShadeJar>().configureEach { notCompatibleWithConfigurationCache("JvmDowngrader") }
tasks.matching { it.name.startsWith("preRun") }.configureEach { notCompatibleWithConfigurationCache("Unimined") }
