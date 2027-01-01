package net.aoba.module.modules.combat;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.utils.player.CombatHand;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;

/**
 * Throws splash potions at your own feet: healing when your health is low, fire resistance
 * when you are burning, and strength or speed when they have run out. Your view really does look down for the throw.
 */
public class AutoPot extends Module implements TickListener {
	private final FloatSetting health = FloatSetting.builder().id("autopot_health").displayName("Health")
			.description("Heal when your health (with absorption) is at or below this.").defaultValue(12f)
			.minValue(2f).maxValue(19f).step(1f).build();
	private final BooleanSetting buffs = BooleanSetting.builder().id("autopot_buffs").displayName("Strength And Speed")
			.description("Also throw strength and speed splash potions when you do not have the effect.")
			.defaultValue(true).build();
	private final BooleanSetting refill = BooleanSetting.builder().id("autopot_refill").displayName("Refill Hotbar")
			.description("Move healing potions from the inventory into empty hotbar slots.").defaultValue(true)
			.build();
	private final FloatSetting delay = FloatSetting.builder().id("autopot_delay").displayName("Delay")
			.description("Ticks between potions.").defaultValue(10f).minValue(5f).maxValue(40f).step(1f).build();

	private int cooldown;
	private int slot = -1;
	private float pitch;

	public AutoPot() {
		super("AutoPot");
		setCategory(Category.of("Combat"));
		setDescription("Heals and buffs you with splash potions.");
		addSetting(health);
		addSetting(buffs);
		addSetting(refill);
		addSetting(delay);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		cooldown = 0;
		slot = -1;
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		if (slot >= 0 && MC.player != null)
			MC.player.setXRot(pitch);
		slot = -1;
		CombatHand.giveBack();
		CombatHand.release(this);
	}

	@Override
	public void onToggle() {
	}

	private static boolean gives(ItemStack stack, Holder<MobEffect> effect) {
		if (!stack.is(Items.SPLASH_POTION))
			return false;
		PotionContents contents = stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY);
		for (MobEffectInstance instance : contents.getAllEffects())
			if (instance.getEffect().equals(effect))
				return true;
		return false;
	}

	private int hotbar(Holder<MobEffect> effect) {
		for (int i = 0; i < 9; i++)
			if (gives(MC.player.getInventory().getItem(i), effect))
				return i;
		return -1;
	}

	private int wanted() {
		if (MC.player.getHealth() + MC.player.getAbsorptionAmount() <= health.getValue()) {
			int heal = hotbar(MobEffects.INSTANT_HEALTH);
			if (heal >= 0)
				return heal;
		}
		if (MC.player.isOnFire() && !MC.player.hasEffect(MobEffects.FIRE_RESISTANCE)) {
			int fire = hotbar(MobEffects.FIRE_RESISTANCE);
			if (fire >= 0)
				return fire;
		}
		if (buffs.getValue()) {
			if (!MC.player.hasEffect(MobEffects.STRENGTH) && hotbar(MobEffects.STRENGTH) >= 0)
				return hotbar(MobEffects.STRENGTH);
			if (!MC.player.hasEffect(MobEffects.SPEED) && hotbar(MobEffects.SPEED) >= 0)
				return hotbar(MobEffects.SPEED);
		}
		return -1;
	}

	private void refillHotbar() {
		if (MC.player.containerMenu != MC.player.inventoryMenu || !MC.player.inventoryMenu.getCarried().isEmpty())
			return;
		for (int empty = 0; empty < 9; empty++) {
			if (!MC.player.getInventory().getItem(empty).isEmpty())
				continue;
			for (int i = 9; i <= 35; i++)
				if (gives(MC.player.getInventory().getItem(i), MobEffects.INSTANT_HEALTH)) {
					MC.gameMode.handleContainerInput(MC.player.inventoryMenu.containerId, i, empty,
							ContainerInput.SWAP, MC.player);
					return;
				}
			return;
		}
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.level == null || MC.gameMode == null)
			return;
		CombatHand.tick();

		// Second tick: the server has seen us look down, so throw and look back.
		if (slot >= 0) {
			CombatHand.claim(this);
			CombatHand.borrow(slot);
			MC.gameMode.useItem(MC.player, InteractionHand.MAIN_HAND);
			MC.player.setXRot(pitch);
			slot = -1;
			cooldown = Math.round(delay.getValue());
			CombatHand.release(this);
			return;
		}
		if (cooldown > 0) {
			cooldown--;
			return;
		}
		if (refill.getValue())
			refillHotbar();
		// In the air the potion would miss you.
		if (CombatHand.busy() || !CombatHand.free(this) || !MC.player.onGround())
			return;
		int found = wanted();
		if (found < 0)
			return;
		slot = found;
		pitch = MC.player.getXRot();
		CombatHand.claim(this);
		CombatHand.borrow(found);
		MC.player.setXRot(90f);
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}
}
