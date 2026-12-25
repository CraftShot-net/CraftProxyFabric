package net.fabricmc.tinyremapper.extension.mixin.common;

/**
 * Unimined (Minecraft 1.8.9) creates this class of tiny-remapper while it prepares Minecraft, but Fabric Loom brings
 * a newer version without it. It only has to exist. Can go once Unimined works with tiny-remapper 0.12 or newer.
 */
public final class Logger {
	public enum Level {
		INFO, WARN, ERROR
	}

	public Logger(Level level) {
	}

	public void info(String message) {
		System.out.println(message);
	}

	public void warn(String message) {
		System.out.println(message);
	}

	public void error(String message) {
		System.err.println(message);
	}
}
