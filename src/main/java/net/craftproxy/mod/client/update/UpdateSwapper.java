package net.craftproxy.mod.client.update;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.TimeUnit;

/**
 * Stand-alone helper that installs a downloaded update after Minecraft has exited.
 * <p>
 * Windows keeps the running mod jar locked, so {@link AutoUpdater} copies this class into a temp folder and
 * starts it with the game's own Java as a separate process. It waits for the game to exit, then moves the old
 * jar aside, moves the new one into the mods folder and deletes the old one. If the new jar cannot be moved in,
 * the old one is put back, so the mods folder never ends up with no CraftProxy or with two of them.
 * <p>
 * Uses only the JDK and no nested or anonymous classes: this single class file is all the helper process has.
 * <p>
 * Arguments: {@code <game pid> <old jar> <downloaded jar> <target jar>}. On 1.8.9 the pid is not used.
 */
public final class UpdateSwapper {
    private static final int ATTEMPTS = 120;
    private static final long RETRY_MS = 500;

    private UpdateSwapper() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 4) {
            System.err.println("usage: UpdateSwapper <pid> <old jar> <new jar> <target jar>");
            System.exit(2);
        }
        //? if >=1.13
        long pid = Long.parseLong(args[0]);
        Path oldJar = Paths.get(args[1]);
        Path newJar = Paths.get(args[2]);
        Path target = Paths.get(args[3]);

        //? if >=1.13 {
        ProcessHandle game = ProcessHandle.of(pid).orElse(null);
        if (game != null) {
            // A game session can last many hours; there is nothing to do until it ends.
            game.onExit().get();
        }
        //?} else {
        /*// Java 8 has no ProcessHandle: the game holds the other end of our input, which closes when it is gone.
        while (System.in.read() != -1) {
        }
        *///?}

        if (!Files.isRegularFile(newJar)) {
            System.err.println("[CraftProxy] Downloaded jar is missing, nothing to install.");
            System.exit(1);
        }
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            String result = swap(oldJar, newJar, target);
            if (result == null) {
                System.out.println("[CraftProxy] Update installed: " + target);
                return;
            }
            System.out.println("[CraftProxy] Attempt " + attempt + " failed: " + result);
            TimeUnit.MILLISECONDS.sleep(RETRY_MS);
        }
        System.err.println("[CraftProxy] Giving up; the update is tried again on the next start.");
        System.exit(1);
    }

    /** One attempt; {@code null} on success, otherwise why it failed. Public for the in-process path. */
    public static String swap(Path oldJar, Path newJar, Path target) {
        if (!Files.isRegularFile(newJar)) return "downloaded jar is missing";
        // ".jar.old" is not loaded by any mod loader, so a leftover never becomes a duplicate mod.
        Path aside = oldJar.resolveSibling(oldJar.getFileName() + ".old");
        try {
            if (Files.exists(oldJar)) {
                Files.move(oldJar, aside, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            return "old jar is still in use (" + e.getMessage() + ")";
        }
        try {
            Files.move(newJar, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            try {
                if (Files.exists(aside)) Files.move(aside, oldJar, StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception restore) {
                return "could not install the new jar nor restore the old one: " + restore.getMessage();
            }
            return "could not install the new jar (" + e.getMessage() + ")";
        }
        try {
            Files.deleteIfExists(aside);
        } catch (Exception ignored) {
            // Harmless: the loader ignores it, and the next update run removes it.
        }
        return null;
    }
}
