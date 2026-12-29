package net.aoba.utils.player;

import net.minecraft.client.Minecraft;

/**
 * Who gets the player's hands when several automations want them. Highest first:
 * emergency eating, fighting, ordinary eating, work (mining, building, farming, fishing).
 * A module claims its level while it is busy; anything below waits for the claim to lapse.
 */
public final class Priority {
	public static final int WORK = 0, EAT = 1, FIGHT = 2, SURVIVE = 3;

	private static final Minecraft MC = Minecraft.getInstance();
	private static final int[] AT = new int[4], HOLD = { -1, -1, -1, -1 };

	private Priority() {
	}

	public static void claim(int level, int ticks) {
		if (MC.player == null)
			return;
		AT[level] = MC.player.tickCount;
		HOLD[level] = ticks;
	}

	/** True while something more important than this level is going on. */
	public static boolean blocked(int level) {
		if (MC.player == null)
			return false;
		for (int i = level + 1; i < AT.length; i++) {
			// A negative age means the player respawned or changed world.
			int age = MC.player.tickCount - AT[i];
			if (age >= 0 && age <= HOLD[i])
				return true;
		}
		return false;
	}
}
