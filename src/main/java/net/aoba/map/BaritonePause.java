package net.aoba.map;

import static net.aoba.AobaClient.MC;

import java.util.Set;

import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.utils.player.Priority;

/**
 * Gives Baritone its place in the priority order: its jobs are work, so they are paused while
 * eating or fighting. Only jobs started through a "#" command that passed through the client count.
 */
public final class BaritonePause implements TickListener {
	private static final Set<String> STARTS = Set.of("goto", "mine", "explore", "farm", "follow", "tunnel", "build",
			"path", "thisway", "come", "axis", "surface", "litematica");
	// Not "elytra": pausing a flight would drop the player out of the sky.
	private static final Set<String> STOPS = Set.of("stop", "cancel", "forcecancel");

	private static boolean working, paused, userPaused, sending;
	private static Object world;

	/** Called with every chat line that starts with "#". */
	public static void sent(String message) {
		if (sending || !message.startsWith("#"))
			return;
		String word = message.substring(1).trim().split(" ", 2)[0].toLowerCase(java.util.Locale.ROOT);
		if (STARTS.contains(word)) {
			working = true;
			// A new command runs even if the old one was paused.
			paused = false;
		} else if (STOPS.contains(word)) {
			working = paused = userPaused = false;
		} else if (word.equals("pause")) {
			userPaused = true;
		} else if (word.equals("resume")) {
			userPaused = paused = false;
		}
	}

	private static boolean send(String command) {
		sending = true;
		try {
			return Pathing.command(command);
		} finally {
			sending = false;
		}
	}

	@Override
	public void onTick(TickEvent.Pre event) {
	}

	@Override
	public void onTick(TickEvent.Post event) {
		if (MC.level != world) {
			world = MC.level;
			working = paused = userPaused = false;
		}
		if (MC.player == null || !working || userPaused)
			return;
		if (Priority.blocked(Priority.WORK)) {
			if (!paused)
				paused = send("pause");
		} else if (paused) {
			send("resume");
			paused = false;
		}
	}
}
