package net.aoba.module.modules.misc;

import net.aoba.module.TickModule;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.StringSetting;
import net.aoba.utils.player.Priority;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

/** Remembers which item goes in which hotbar slot and refills it from your inventory. */
public class HotbarKit extends TickModule {
	private final StringSetting layout = text("layout", "Layout", "");
	private final BooleanSetting save = flag("save", "Save Current Hotbar", false);
	private final FloatSetting low = number("low", "Refill Below", 8f, 1f, 63f, 1f);
	private int wait;

	public HotbarKit() {
		super("HotbarKit", "Misc", "Keeps your hotbar laid out and topped up.");
	}

	private static String id(ItemStack stack) {
		return stack.isEmpty() ? "-" : BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
	}

	private void remember() {
		StringBuilder all = new StringBuilder();
		for (int i = 0; i < 9; i++)
			all.append(i == 0 ? "" : ",").append(id(MC.player.getInventory().getItem(i)));
		layout.setValue(all.toString());
		sendChatMessage("HotbarKit: hotbar saved.");
	}

	@Override
	protected void tick() {
		if (save.getValue() || layout.getValue().isBlank()) {
			save.setValue(false);
			remember();
		}
		if (wait > 0) {
			wait--;
			return;
		}
		if (Priority.containerOpen() || !MC.player.containerMenu.getCarried().isEmpty() || Priority.blocked(Priority.WORK))
			return;
		String[] wanted = layout.getValue().split(",");
		var inventory = MC.player.getInventory();
		for (int slot = 0; slot < Math.min(9, wanted.length); slot++) {
			if (wanted[slot].equals("-"))
				continue;
			ItemStack held = inventory.getItem(slot);
			boolean right = id(held).equals(wanted[slot]);
			if (right && (held.getCount() >= low.getValue() || held.getMaxStackSize() == 1))
				continue;
			for (int from = 0; from < 36; from++) {
				ItemStack stack = inventory.getItem(from);
				// Never take from a hotbar slot that already has what it should.
				if (from == slot || !id(stack).equals(wanted[slot])
						|| from < wanted.length && wanted[from].equals(wanted[slot]))
					continue;
				MC.gameMode.handleContainerInput(MC.player.inventoryMenu.containerId, from < 9 ? 36 + from : from, slot, ContainerInput.SWAP,
						MC.player);
				wait = 4;
				return;
			}
		}
	}
}
