/*
 * Port of AutoLogPlus from Numby-hack (cqb13), health condition only. GPL-3.0.
 */
package net.aoba.module.modules.misc;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.network.chat.Component;

public class AutoLog extends Module implements TickListener {
	private final FloatSetting health = FloatSetting.builder().id("autolog_health").displayName("Health")
			.description("Health").defaultValue(6f).minValue(1f).maxValue(19f).step(1f).build();

	public AutoLog() {
		super("AutoLog");
		setCategory(Category.of("Misc"));
		setDescription("Disconnects when your health is low.");
		addSetting(health);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onTick(TickEvent.Pre event) {
	}

	@Override
	public void onTick(TickEvent.Post event) {
		if (MC.player == null || MC.level == null)
			return;
		if (MC.player.isAlive() && MC.player.getHealth() <= health.getValue()) {
			state.setValue(false); // do not log out again on rejoin
			Aoba.getInstance().moduleManager.autoreconnect.stayOut();
			MC.player.connection.getConnection().disconnect(Component.literal("AutoLog: health was low"));
		}
	}
}
