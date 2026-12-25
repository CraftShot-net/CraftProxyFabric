package net.craftproxy.mod.legacy;

import java.awt.FileDialog;
import java.awt.Frame;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** File dialogs without LWJGL 3. Blocks until the dialog is closed. */
public final class NativeFiles {
    private NativeFiles() {
    }

    public static List<Path> open(String title, String filterName, String[] extensions) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            // AWT windows freeze next to LWJGL 2 on macOS, and look foreign on Linux
            if (os.contains("mac")) {
                return run("osascript", "-e", "set out to \"\"",
                        "-e", "repeat with f in (choose file with multiple selections allowed)",
                        "-e", "set out to out & POSIX path of f & linefeed", "-e", "end repeat", "-e", "out");
            }
            if (os.contains("linux")) {
                try {
                    return run("zenity", "--file-selection", "--multiple", "--separator=\n", "--title=" + title,
                            "--file-filter=" + filterName + " | *." + String.join(" *.", extensions));
                } catch (java.io.IOException notInstalled) {
                    // Java's dialog instead
                }
            }
            return awt(title, extensions);
        } catch (Exception e) {
            System.out.println("[CraftProxy] File dialog failed: " + e);
            return List.of();
        }
    }

    private static List<Path> run(String... command) throws Exception {
        Process process = new ProcessBuilder(command).start();
        List<Path> files = new ArrayList<>();
        try (BufferedReader out = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = out.readLine()) != null; ) if (!line.trim().isEmpty()) files.add(Path.of(line));
        }
        process.waitFor();
        return files;
    }

    private static List<Path> awt(String title, String[] extensions) {
        Frame owner = new Frame();
        try {
            FileDialog dialog = new FileDialog(owner, title, FileDialog.LOAD);
            dialog.setMultipleMode(true);
            // Windows ignores name filters and takes a pattern here
            dialog.setFile("*." + String.join(";*.", extensions));
            dialog.setVisible(true);
            List<Path> files = new ArrayList<>();
            for (File file : dialog.getFiles()) files.add(file.toPath());
            return files;
        } finally {
            owner.dispose();
        }
    }
}
