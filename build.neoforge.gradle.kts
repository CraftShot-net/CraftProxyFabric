plugins {
	id("mod-platform")
	id("net.neoforged.moddev")
}

stonecutter {
	// Mojang renamed ResourceLocation to Identifier in 1.21.11.
	replacements.string(current.parsed >= "1.21.11") {
		replace("ResourceLocation", "Identifier")
	}
}

platform {
	loader = "neoforge"
	dependencies {
		required("minecraft") { forgeLikeVersionRange = prop("deps.minecraft_range") }
		required("neoforge") { forgeLikeVersionRange = prop("deps.neoforge_range") }
	}
}

neoForge {
	version = prop("deps.neoforge")
	runs {
		register("client") {
			client()
			gameDirectory = layout.projectDirectory.dir(providers.gradleProperty("dev.runDir").getOrElse("run"))
			ideName = "" // the run configurations are in .idea/runConfigurations
			jvmArguments.addAll(propsList("mod", "dev_jvm_args"))
			// Extra game arguments, e.g. -Pdev.args="--username Guest" (--args would replace the ones of the run).
			providers.gradleProperty("dev.args").orNull?.let { programArguments.addAll(it.split(" ")) }
			// Log in with a real Microsoft account through DevAuth (see README).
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
	mods {
		register(prop("mod.id")) { sourceSet(sourceSets["main"]) }
	}
}

repositories {
	mavenCentral()
	strictMaven("https://pkgs.dev.azure.com/djtheredstoner/DevAuth/_packaging/public/maven/v1", "me.djtheredstoner") { name = "DevAuth" }
}

dependencies {
	// Opus for voice calls, pure Java (no natives); bundled inside the mod jar.
	implementation("io.github.jaredmdobson:concentus:1.0.2")
	jarJar("io.github.jaredmdobson:concentus:1.0.2")
	"additionalRuntimeClasspath"("io.github.jaredmdobson:concentus:1.0.2")
	// Dev-only: Microsoft login for the dev client, never part of the built jar.
	runtimeOnly("me.djtheredstoner:DevAuth-neoforge:${prop("deps.devauth")}")
}

tasks.named("createMinecraftArtifacts") {
	dependsOn(tasks.named("stonecutterGenerate"))
}
