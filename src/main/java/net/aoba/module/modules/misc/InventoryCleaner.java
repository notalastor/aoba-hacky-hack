package net.aoba.module.modules.misc;

import net.aoba.module.TickModule;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.StringSetting;
import net.aoba.utils.player.Priority;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

/** Throws away the items you list. */
public class InventoryCleaner extends TickModule {
	private final StringSetting junk = text("junk", "Junk Items",
			"rotten_flesh,poisonous_potato,spider_eye,cobbled_deepslate,diorite,andesite,granite,tuff,gravel");
	private final BooleanSetting hotbar = flag("hotbar", "Also Hotbar", false);
	private final FloatSetting delay = number("delay", "Delay", 3f, 1f, 20f, 1f);
	private int wait;

	public InventoryCleaner() {
		super("InventoryCleaner", "Misc", "Drops the junk items you list.");
	}

	private boolean isJunk(ItemStack stack) {
		if (stack.isEmpty())
			return false;
		String name = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		for (String part : junk.getValue().split(","))
			if (name.equals(part.trim()))
				return true;
		return false;
	}

	@Override
	protected void tick() {
		if (wait > 0) {
			wait--;
			return;
		}
		if (Priority.containerOpen() || !MC.player.containerMenu.getCarried().isEmpty())
			return;
		for (int i = hotbar.getValue() ? 0 : 9; i < 36; i++) {
			if (!isJunk(MC.player.getInventory().getItem(i)))
				continue;
			MC.gameMode.handleContainerInput(MC.player.inventoryMenu.containerId, i < 9 ? 36 + i : i, 1,
					ContainerInput.THROW, MC.player);
			wait = delay.getValue().intValue();
			return;
		}
	}
}
