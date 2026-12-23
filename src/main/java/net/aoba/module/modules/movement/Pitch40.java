/*
 * Port of pitch40 ElytraFly mode as popularised by Meteor Client. GPL-3.0.
 */
package net.aoba.module.modules.movement;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.FloatSetting;
import net.aoba.utils.FindItemResult;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class Pitch40 extends Module implements TickListener {
	private final FloatSetting minHeight = FloatSetting.builder().id("pitch40_min").displayName("Min Height")
			.description("Min Height").defaultValue(180f).minValue(-64f).maxValue(1000f).step(1f).build();
	private final FloatSetting maxHeight = FloatSetting.builder().id("pitch40_max").displayName("Max Height")
			.description("Max Height").defaultValue(260f).minValue(-44f).maxValue(1100f).step(1f).build();

	public Pitch40() {
		super("Pitch40");
		setCategory(Category.of("Movement"));
		setDescription("Takes off, climbs with rockets, then flies the pitch 40 pattern.");
		addSetting(minHeight);
		addSetting(maxHeight);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
	}

	private enum Phase {
		TAKEOFF, CLIMB, CYCLE
	}

	private Phase phase = Phase.TAKEOFF;
	private boolean diving = true;
	private int rocketWait, ticks;

	@Override
	public void onToggle() {
		phase = Phase.TAKEOFF;
		diving = true;
		rocketWait = 0;
		ticks = 0;
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.level == null)
			return;
		ItemStack chest = MC.player.getItemBySlot(EquipmentSlot.CHEST);
		if (!chest.is(Items.ELYTRA)) {
			stop("Wear an elytra first.");
			return;
		}
		if (chest.getMaxDamage() - chest.getDamageValue() <= 15) {
			stop("Elytra almost broken. Land now.");
			return;
		}
		double low = minHeight.getValue();
		double high = Math.max(maxHeight.getValue(), low + 20);
		double y = MC.player.getY();
		ticks++;
		rocketWait--;

		if (!MC.player.isFallFlying()) {
			if (MC.player.onGround()) {
				// A cycle that ends on the ground is a landing, not a new takeoff.
				if (phase == Phase.CYCLE) {
					stop("Landed.");
					return;
				}
				phase = Phase.TAKEOFF;
				MC.player.jumpFromGround();
			} else if (MC.player.getDeltaMovement().y < 0 && ticks % 4 == 0) {
				MC.player.connection.send(new ServerboundPlayerCommandPacket(MC.player,
						ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
			}
			return;
		}

		if (phase == Phase.TAKEOFF || (phase == Phase.CYCLE && y < low - 15))
			phase = Phase.CLIMB;

		if (phase == Phase.CLIMB) {
			turnTo(-60);
			if (y >= high) {
				phase = Phase.CYCLE;
				diving = true;
			} else if (rocketWait <= 0) {
				useRocket();
			}
			return;
		}

		// Dive until the lower height, then pull up until the upper one or speed runs out.
		if (diving && y <= low)
			diving = false;
		else if (!diving && (y >= high || MC.player.getDeltaMovement().horizontalDistance() < 0.4))
			diving = true;
		turnTo(diving ? 40 : -40);
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}

	private void turnTo(float pitch) {
		float current = MC.player.getXRot();
		MC.player.setXRot(current + Math.max(-8f, Math.min(8f, pitch - current)));
	}

	private void useRocket() {
		FindItemResult rocket = findInHotbar(Items.FIREWORK_ROCKET);
		if (rocket.slot() < 0 || !swap(rocket.slot(), true)) {
			stop("No fireworks in your hotbar.");
			return;
		}
		MC.gameMode.useItem(MC.player, rocket.slot() == 45 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
		swapBack();
		rocketWait = 30;
	}

	private void stop(String reason) {
		sendChatMessage("Pitch40: " + reason);
		state.setValue(false);
	}
}
