/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.module.modules.combat;

import net.aoba.Aoba;
import net.aoba.event.events.PlayerDeathEvent;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.PlayerDeathListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.FloatSetting;

public class AutoRespawn extends Module implements PlayerDeathListener, TickListener {

	private final FloatSetting respawnDelay = FloatSetting.builder().id("autorespawn_delay").displayName("Delay")
			.description("The delay between dying and automatically respawning.").defaultValue(0.0f).minValue(0.0f)
			.maxValue(100.0f).step(1.0f).build();

    private int tick = -1;

	public AutoRespawn() {
		super("AutoRespawn");

		setCategory(Category.of("Combat"));
		setDescription("Automatically respawns when you die.");

		addSetting(respawnDelay);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(PlayerDeathListener.class, this);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(PlayerDeathListener.class, this);
		tick = -1;
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onToggle() {

	}

	@Override
	public void onPlayerDeath(PlayerDeathEvent readPacketEvent) {
		// This runs while the death screen is still being set up: respawning from here opened
		// the screen again inside itself until the game crashed. Do it on a later tick.
		if (tick < 0)
			tick = 0;
		readPacketEvent.cancel();
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (tick < 0)
			return;
		if (tick < respawnDelay.getValue()) {
			tick++;
		} else {
			tick = -1;
			respawn();
		}
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}

	private void respawn() {
		MC.player.respawn();
		MC.gui.setScreen(null);
	}
}
