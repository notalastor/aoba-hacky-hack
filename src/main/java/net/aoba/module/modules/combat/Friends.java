package net.aoba.module.modules.combat;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.StringSetting;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * Players the combat modules leave alone. The list always counts; switching the module on
 * lets you add or remove the player you are looking at with the middle mouse button.
 */
public class Friends extends Module implements TickListener {
	private final StringSetting names = StringSetting.builder().id("friends_names").displayName("Names")
			.description("Player names, separated by commas.").defaultValue("").build();
	private boolean held;

	public Friends() {
		super("Friends");
		setCategory(Category.of("Combat"));
		setDescription("Combat modules skip these players. On: middle click a player to add or remove them.");
		addSetting(names);
	}

	private Set<String> list() {
		Set<String> list = new LinkedHashSet<>();
		for (String name : names.getValue().split(","))
			if (!name.isBlank())
				list.add(name.trim().toLowerCase(Locale.ROOT));
		return list;
	}

	/** Whether this is a player the combat modules must leave alone. */
	public static boolean is(Entity entity) {
		return entity instanceof Player player && Aoba.getInstance().moduleManager.friends.list()
				.contains(player.getName().getString().toLowerCase(Locale.ROOT));
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		held = true;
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
		boolean down = MC.options.keyPickItem.isDown();
		if (down && !held && MC.player != null && MC.gui.screen() == null
				&& MC.crosshairPickEntity instanceof Player player) {
			Set<String> list = list();
			String name = player.getName().getString();
			boolean added = list.add(name.toLowerCase(Locale.ROOT));
			if (!added)
				list.remove(name.toLowerCase(Locale.ROOT));
			names.setValue(String.join(", ", list));
			sendChatMessage(name + (added ? " is now a friend." : " is no longer a friend."));
		}
		held = down;
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}
}
