package net.craftproxy.mod.legacy.mc;

import java.awt.Desktop;
import java.io.File;
import java.net.URI;
import java.util.Locale;

public final class Util {
    private static final Platform PLATFORM = new Platform();

    private Util() {
    }

    public static Platform getPlatform() {
        return PLATFORM;
    }

    public static final class Platform {
        public void openUri(URI uri) {
            open(uri.toString());
        }

        public void openFile(File file) {
            open(file.getAbsolutePath());
        }

        /** The target is one argument of its own, never part of a shell command. */
        private static void open(String target) {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            Thread thread = new Thread(() -> {
                try {
                    if (os.contains("win")) {
                        new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", target).start();
                    } else if (os.contains("mac")) {
                        new ProcessBuilder("open", target).start();
                    } else {
                        new ProcessBuilder("xdg-open", target).start();
                    }
                } catch (Exception e) {
                    try {
                        if (target.contains("://")) Desktop.getDesktop().browse(URI.create(target));
                        else Desktop.getDesktop().open(new File(target));
                    } catch (Exception second) {
                        System.err.println("[CraftProxy] Could not open " + target + ": " + second);
                    }
                }
            }, "CraftProxy-Open");
            thread.setDaemon(true);
            thread.start();
        }
    }
}
