/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.module.modules.misc;

import net.aoba.Aoba;
import net.aoba.event.events.ReceivePacketEvent;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.utils.player.Priority;
import net.aoba.event.listeners.ReceivePacketListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.utils.FindItemResult;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;

public class AutoFish extends Module implements ReceivePacketListener, TickListener {
	/** A fight or a meal took the rod away; cast again afterwards. */
	private boolean interrupted;
	private int calm;

	private final BooleanSetting autoSwitch = BooleanSetting.builder().id("autofish_autoswitch").displayName("Auto Switch")
			.description("Automatically switch to fishing rod before casting.").defaultValue(true).build();

	private final BooleanSetting autoToggle = BooleanSetting.builder().id("autofish_autotoggle").displayName("Auto Toggle")
			.description("Automatically toggles off if no fishing rod is found in the hotbar.").defaultValue(false)
			.build();

	public AutoFish() {
		super("AutoFish");

		setCategory(Category.of("Misc"));
		setDescription("Automatically fishes for you.");

		addSetting(autoSwitch);
		addSetting(autoToggle);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(ReceivePacketListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(ReceivePacketListener.class, this);
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		interrupted = false;

		if(MC.player == null) 
			return;
		
		FindItemResult rod = find(Items.FISHING_ROD);

		if (autoSwitch.getValue()) {
			if (rod.found() && rod.isHotbar()) {
				swap(rod.slot(), false);
			} else {
				if (!autoToggle.getValue())
					return;

				toggle();
				return;
			}
		}
		// Cast straight away instead of waiting for a bite that can't happen.
		if (MC.player.fishing == null && MC.player.getMainHandItem().is(Items.FISHING_ROD))
			MC.gameMode.useItem(MC.player, InteractionHand.MAIN_HAND);
	}

	@Override
	public void onToggle() {

	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.gameMode == null)
			return;
		if (Priority.blocked(Priority.WORK) || MC.player.isUsingItem()) {
			interrupted = true;
			calm = 0;
			return;
		}
		// Give the other module a second to hand the hotbar back.
		if (!interrupted || ++calm < 20)
			return;
		interrupted = false;
		if (MC.player.fishing == null)
			castRod(1);
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}

	private void castRod(int count) {
		FindItemResult rod = find(Items.FISHING_ROD);

		if (autoSwitch.getValue()) {
			if (rod.found() && rod.isHotbar()) {
				swap(rod.slot(), false);
			} else {
				if (!autoToggle.getValue())
					return;

				toggle();
			}
		}

		for (int i = 0; i < count; i++) {
			MC.gameMode.useItem(MC.player, InteractionHand.MAIN_HAND);
		}
	}

	@Override
	public void onReceivePacket(ReceivePacketEvent readPacketEvent) {
		Packet<?> packet = readPacketEvent.GetPacket();

		if (packet instanceof ClientboundSoundPacket soundPacket) {
            if (soundPacket.getSound().value().equals(SoundEvents.FISHING_BOBBER_SPLASH)
					// Ignore other people's bobbers.
					&& MC.player != null && MC.player.fishing != null && !Priority.blocked(Priority.WORK) && MC.player.fishing.distanceToSqr(
							soundPacket.getX(), soundPacket.getY(), soundPacket.getZ()) < 4) {
				castRod(2);
			}
		}
	}
}
