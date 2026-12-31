package net.aoba.module.modules.combat;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.Equippable;

/** Wears the best armor you carry. An elytra you put on is left alone. */
public class AutoArmor extends Module implements TickListener {
	private static final EquipmentSlot[] SLOTS = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
			EquipmentSlot.FEET };

	private final FloatSetting delay = FloatSetting.builder().id("autoarmor_delay").displayName("Delay")
			.description("Ticks between swaps.").defaultValue(4f).minValue(1f).maxValue(20f).step(1f).build();
	private int cooldown;

	public AutoArmor() {
		super("AutoArmor");
		setCategory(Category.of("Combat"));
		setDescription("Puts on the best armor from your inventory.");
		addSetting(delay);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		cooldown = 0;
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
	}

	@Override
	public void onToggle() {
	}

	/** How good a piece is in its slot; 0 for anything that is not armor. */
	private static double score(ItemStack stack, EquipmentSlot slot) {
		Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
		if (equippable == null || equippable.slot() != slot)
			return 0;
		double score = 0;
		for (ItemAttributeModifiers.Entry entry : stack
				.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers()) {
			if (entry.attribute().equals(Attributes.ARMOR))
				score += entry.modifier().amount();
			else if (entry.attribute().equals(Attributes.ARMOR_TOUGHNESS))
				score += entry.modifier().amount() * 0.5;
		}
		if (score <= 0)
			return 0;
		for (var enchantment : stack.getEnchantments().entrySet()) {
			if (enchantment.getKey().is(Enchantments.PROTECTION))
				score += enchantment.getIntValue() * 1.0;
			else if (enchantment.getKey().is(Enchantments.BLAST_PROTECTION))
				score += enchantment.getIntValue() * 1.1;
			else if (enchantment.getKey().is(Enchantments.BINDING_CURSE))
				return 0;
		}
		return score;
	}

	private void click(int slot, ContainerInput input) {
		MC.gameMode.handleContainerInput(MC.player.inventoryMenu.containerId, slot, 0, input, MC.player);
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.gameMode == null || !MC.player.isAlive())
			return;
		if (MC.player.containerMenu != MC.player.inventoryMenu || !MC.player.inventoryMenu.getCarried().isEmpty())
			return;
		if (cooldown > 0) {
			cooldown--;
			return;
		}
		for (int i = 0; i < SLOTS.length; i++) {
			ItemStack worn = MC.player.getItemBySlot(SLOTS[i]);
			if (worn.is(Items.ELYTRA))
				continue;
			double best = score(worn, SLOTS[i]);
			int from = -1;
			for (int slot = 0; slot <= 35; slot++) {
				double score = score(MC.player.getInventory().getItem(slot), SLOTS[i]);
				if (score > best) {
					best = score;
					from = slot;
				}
			}
			if (from < 0)
				continue;
			int menu = from < 9 ? 36 + from : from, armor = 5 + i;
			if (worn.isEmpty()) {
				click(menu, ContainerInput.QUICK_MOVE);
			} else {
				click(menu, ContainerInput.PICKUP);
				click(armor, ContainerInput.PICKUP);
				click(menu, ContainerInput.PICKUP);
			}
			cooldown = Math.round(delay.getValue());
			return;
		}
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}
}
