package net.craftproxy.mod;

import net.minecraft.resources.Identifier;

public final class CraftProxy {
	public static final String MOD_ID = "craftproxy";

	private CraftProxy() {
	}

	public static Identifier id(String path) {
		//? if >=1.21 {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
		//?} else {
		//return new Identifier(MOD_ID, path);
		//?}
	}
}
