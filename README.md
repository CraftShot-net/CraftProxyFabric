# CraftProxy

Host your Minecraft world to the public. Only the host needs the mod.

## Supported versions

One codebase, built for every version with [Stonecutter](https://stonecutter.kikugie.dev/)
(based on [stonecutter-mod-template](https://github.com/rotgruengelb/stonecutter-mod-template)).
The versions are the most played modpack versions on Modrinth:

| Minecraft      | Java | Loaders          | Notes                              |
|----------------|------|------------------|------------------------------------|
| 26.4 – 26.4.1  | 25   | Fabric           | version kept in git (`vcsVersion`) |
| 26.3           | 25   | Fabric           |                                    |
| 26.2           | 25   | Fabric           |                                    |
| 26.1 – 26.1.2  | 25   | Fabric           |                                    |
| 1.21.11        | 21   | Fabric           |                                    |
| 1.21 – 1.21.1  | 21   | Fabric, NeoForge |                                    |
| 1.20.1         | 17   | Fabric, Forge    |                                    |
| 1.8.9          | 8    | Forge            | adapters in `src/legacy`           |

## Development

Requires Java 25 to run Gradle; the Java 17/21 toolchains are downloaded automatically.

```bash
./gradlew buildAndCollect          # build all versions -> build/libs/<version>/
./gradlew :1.21.1-fabric:build     # build a single version
./gradlew runActiveClient          # run the client of the active version
./gradlew "Set active project to 1.20.1-fabric"   # switch the version shown in src/
```

Always switch back to `26.4-fabric` (`./gradlew "Reset active project"`) before committing,
so `src/` stays in the committed state.

### Logging in with a real account

Dev clients include [DevAuth](https://github.com/DJtheRedstoner/DevAuth) (dev runtime only, never in the built jar).
On the first start it prints a Microsoft login link in the console; log in in your browser.
The account `main` from `~/.devauth/config.toml` is used (`-Ddevauth.account=main`).
Tokens are cached in `~/.devauth/`. Delete that folder to log out. To start offline,
remove the `devauth` JVM arguments from the client run in `build.fabric.gradle.kts`
(Loom then uses a random `Player###` name).

### Version-specific code

Code that differs between versions uses Stonecutter comments:

```java
//? if >=1.21.9 {
mc.player.sendSystemMessage(message);
//?} else {
/*mc.player.displayClientMessage(message, false);
*///?}
```

Most API differences are hidden behind `net.craftproxy.mod.client.compat`:

* `ClientCompat` – screens, toasts, LAN publishing, chat, identifiers
* `Gfx` – GUI drawing (`GuiGraphics` before 26.1, `GuiGraphicsExtractor` since)
* `SkinData` – version independent player skin

`ResourceLocation` (before 1.21.11) and `Identifier` are swapped automatically, see `build.fabric.gradle.kts`.

### Minecraft 1.8.9

The shared code in `src/main` is compiled for 1.8.9 as if it were 1.20.1: `build.legacy.gradle.kts` redirects its
imports of `net.minecraft`, `com.mojang.blaze3d` and `java.net.http` to the adapters in `src/legacy`. If shared code
uses a new Minecraft method, add it to the adapter; use `//? if >=1.13` for what 1.8.9 cannot do. The code may use
Java 21 syntax and is converted to Java 8 for the game. Needs Gradle on Java 25 or 26, newer ones fail.
There are no mixins on 1.8.9: capes, name badges and the own name tag are Forge events in `PlayerCosmetics`.

### Loader-specific code

Only `Platform` (paths, versions, other mods) and the classes in `net.craftproxy.mod.client.platform`
(events, key mappings, commands) know the mod loader. The events call the `on...` methods of
`MCTunnelClient`, so everything else works on every loader. Loader conditions look like
`//? if neoforge {`. NeoForge 1.21.1 covers Minecraft 1.21.1 only.

### Adding a Minecraft version

1. Add `match("<version>", "fabric")` in `settings.gradle.kts`, plus `"neoforge"` or `"forge"` if wanted.
2. Add a `[fabric."<version>"]` table with `deps.minecraft` and `deps.fabric-api` in `stonecutter.properties.toml`.
3. Build it and fix compile errors with Stonecutter conditions or `compat` helpers.

### Releasing

Bump `mod.version` in `stonecutter.properties.toml`, update `CHANGELOG.md` and push a matching tag.
`.github/workflows/release.yml` builds all versions and publishes them (configure the `PUB_*`
variables/secrets, see `.env.template`).

## License

All rights reserved, see [LICENSE](LICENSE). Playing with the mod, modpacks and videos are allowed; copying the code
or publishing changed versions is not.

The chat emoji are [Twemoji](https://github.com/jdecked/twemoji) (© Twitter and other contributors),
licensed under [CC-BY 4.0](https://creativecommons.org/licenses/by/4.0/).

The font of the menus is [Inter](https://github.com/rsms/inter) (© The Inter Project Authors), cut down to the needed
characters and licensed under the [SIL Open Font License 1.1](src/main/resources/assets/craftproxy/font/inter_ofl.txt).
