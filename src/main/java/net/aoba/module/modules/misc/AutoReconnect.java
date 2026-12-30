package net.aoba.module.modules.misc;

import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/** Joins the last server again after being disconnected. Leaving the disconnect screen cancels it. */
public class AutoReconnect extends Module {

	private final FloatSetting delay = FloatSetting.builder().id("autoreconnect_delay").displayName("Delay")
			.description("Seconds to wait before rejoining.").defaultValue(10f).minValue(3f).maxValue(120f).step(1f)
			.build();
	private final FloatSetting attempts = FloatSetting.builder().id("autoreconnect_attempts").displayName("Attempts")
			.description("Failed tries in a row before giving up.").defaultValue(20f).minValue(1f).maxValue(100f)
			.step(1f).build();

	private ServerData server;
	/** The session AutoLog left on purpose. */
	private Object leftOnPurpose;
	private int countdown = -1, tried, joined;

	public AutoReconnect() {
		super("AutoReconnect");
		setCategory(Category.of("Misc"));
		setDescription("Rejoins the server after a kick or lost connection.");
		addSettings(delay, attempts);
	}

	@Override
	public void onEnable() {
		countdown = -1;
		tried = 0;
	}

	@Override
	public void onDisable() {
		countdown = -1;
	}

	@Override
	public void onToggle() {
	}

	/** For disconnects that were meant, so they are not undone. */
	public void stayOut() {
		leftOnPurpose = MC.player;
		server = null;
	}

	/** Called every client tick, in a world or not. */
	public void tick() {
		if (MC.level != null && MC.player != null) {
			if (MC.player != leftOnPurpose)
				server = MC.getCurrentServer();
			countdown = -1;
			// Only a stay of a while counts as success, so a server that kicks on join isn't hammered for ever.
			if (++joined > 600)
				tried = 0;
			return;
		}
		joined = 0;
		var screen = MC.gui.screen();
		if (screen instanceof TitleScreen || screen instanceof JoinMultiplayerScreen) {
			// The player left or backed out.
			server = null;
			countdown = -1;
			return;
		}
		if (!state.getValue() || server == null || !(screen instanceof DisconnectedScreen)) {
			countdown = -1;
			return;
		}
		if (countdown < 0) {
			if (tried >= attempts.getValue())
				return;
			countdown = (int) (delay.getValue() * 20);
		} else if (countdown-- == 0) {
			tried++;
			ConnectScreen.startConnecting(new JoinMultiplayerScreen(new TitleScreen()), MC,
					ServerAddress.parseString(server.ip), server, false, null);
		}
	}
}
