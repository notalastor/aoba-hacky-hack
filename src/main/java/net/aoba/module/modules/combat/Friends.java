package net.aoba.module.modules.combat;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import net.aoba.Aoba;
import net.aoba.event.events.MouseClickEvent;
import net.aoba.event.listeners.MouseClickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.StringSetting;
import net.aoba.utils.player.InteractionUtils;
import net.aoba.utils.types.MouseAction;
import net.aoba.utils.types.MouseButton;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Players the combat modules leave alone. The list always counts; switching the module on
 * lets you add or remove the player you are looking at with the middle mouse button.
 */
public class Friends extends Module implements MouseClickListener {
	private final StringSetting names = StringSetting.builder().id("friends_names").displayName("Names")
			.description("Player names, separated by commas.").defaultValue("").build();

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
		Aoba.getInstance().eventManager.AddListener(MouseClickListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(MouseClickListener.class, this);
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onMouseClick(MouseClickEvent event) {
		if (event.button != MouseButton.MIDDLE || event.action != MouseAction.DOWN || MC.player == null
				|| MC.level == null || MC.gui.screen() != null)
			return;
		// Further than hitting range, so a friend can be marked before they are close.
		EntityHitResult hit = InteractionUtils.raycastEntity(e -> e instanceof Player && e != MC.player, 32);
		if (hit == null)
			return;
		Set<String> list = list();
		String name = hit.getEntity().getName().getString();
		boolean added = list.add(name.toLowerCase(Locale.ROOT));
		if (!added)
			list.remove(name.toLowerCase(Locale.ROOT));
		names.setValue(String.join(", ", list));
		sendChatMessage(name + (added ? " is now a friend." : " is no longer a friend."));
	}
}
