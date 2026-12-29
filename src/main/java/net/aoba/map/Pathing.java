package net.aoba.map;

import static net.aoba.AobaClient.MC;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Sends Baritone chat commands. Without Baritone a "#" message would go to the
 * public chat and reveal coordinates, so nothing is sent unless it is loaded.
 */
public final class Pathing {
	private Pathing() {
	}

	public static boolean isAvailable() {
		FabricLoader loader = FabricLoader.getInstance();
		if (loader.isModLoaded("baritone") || loader.isModLoaded("baritone-meteor"))
			return true;
		try {
			Class.forName("baritone.api.BaritoneAPI", false, Pathing.class.getClassLoader());
			return true;
		} catch (ClassNotFoundException e) {
			return false;
		}
	}

	/** @return false if nothing was sent. */
	public static boolean command(String command) {
		if (!isAvailable() || MC.player == null)
			return false;
		BaritonePause.sent("#" + command);
		MC.player.connection.sendChat("#" + command);
		return true;
	}
}
