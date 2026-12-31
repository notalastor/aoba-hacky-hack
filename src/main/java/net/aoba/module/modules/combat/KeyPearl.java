package net.aoba.module.modules.combat;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.utils.FindItemResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;

/** Bind a key to it: one press throws an ender pearl and puts your item back. */
public class KeyPearl extends Module implements TickListener {
	private int previous = -1;
	private int step;

	public KeyPearl() {
		super("KeyPearl");
		setCategory(Category.of("Combat"));
		setDescription("Bind a key to it: throws an ender pearl where you look, then switches back.");
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		previous = -1;
		step = 0;
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		if (previous >= 0 && MC.player != null)
			swap(previous, false);
		previous = -1;
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.gameMode == null)
			return;
		if (step == 0) {
			FindItemResult pearl = findInHotbar(Items.ENDER_PEARL);
			if (!pearl.found() || !pearl.isHotbar() && !pearl.isOffhand()) {
				sendChatMessage("No ender pearl in the hotbar.");
				state.setValue(false);
				return;
			}
			InteractionHand hand = pearl.isOffhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
			if (!pearl.isOffhand()) {
				previous = MC.player.getInventory().getSelectedSlot();
				swap(pearl.slot(), false);
			}
			ItemStack stack = MC.player.getItemInHand(hand);
			SwingAnimation swing = stack.getInteractAnimation();
			if (MC.gameMode.useItem(MC.player, hand) instanceof InteractionResult.Success success
					&& success.swingSource() == InteractionResult.SwingSource.PREDICTED)
				MC.player.swing(hand, swing, false);
			step = 1;
		} else {
			state.setValue(false);
		}
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}
}
