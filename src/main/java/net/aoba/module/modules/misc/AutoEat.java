/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.module.modules.misc;

import net.aoba.utils.player.CombatHand;
import net.aoba.utils.player.Priority;
import net.aoba.event.listeners.TickListener;
import net.aoba.event.events.TickEvent;
import net.aoba.Aoba;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class AutoEat extends Module implements TickListener {
	private int previousSlot = -1;
	private boolean isEating = false;
	private int borrowedFrom = -1, borrowedTo = -1;

	private final BooleanSetting swapBack = BooleanSetting.builder().id("autoeat_swap_back").displayName("Swap Back")
			.description("Whether the player's slot will be switched back to their previous slot after eating.")
			.defaultValue(true).build();

	private final BooleanSetting fillToFull = BooleanSetting.builder().id("autoeat_fill_to_hull")
			.displayName("Fill To Full").description("Whether to fill the player's hunger to full.").defaultValue(true)
			.build();

	private final FloatSetting hungerSetting = FloatSetting.builder().id("autoeat_hunger").displayName("Hunger")
			.description("Determines when AutoEat will trigger.").defaultValue(10f).minValue(1f).maxValue(20f).step(1f)
			.build();

	private final FloatSetting healthSetting = FloatSetting.builder().id("autoeat_health").displayName("Health")
			.description("Determines when AutoEat will trigger based on health.").defaultValue(10f).minValue(1f)
			.maxValue(20f).step(1f).build();

	private final BooleanSetting prioritizeGapples = BooleanSetting.builder().id("autoeat_prioritize_gapples")
			.displayName("Prioritize Gapples").description("Prioritizes enchanted golden apples and golden apples.")
			.defaultValue(true).build();

	public AutoEat() {
		super("AutoEat");

		setCategory(Category.of("Misc"));
		setDescription("Automatically eats the best food in your inventory.");

		addSetting(fillToFull);
		addSetting(swapBack);
		addSetting(hungerSetting);
		addSetting(healthSetting);
		addSetting(prioritizeGapples);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		if (MC.player != null)
			stopEating();
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onToggle() {

	}

	public void setHunger(int hunger) {
		hungerSetting.setValue((float) hunger);
	}

	public void setHealth(float health) {
		healthSetting.setValue(health);
	}

	private boolean shouldEat() {
		if (isEating && fillToFull.getValue()) {
			return MC.player.getFoodData().needsFood();
		} else {
			int foodLevel = MC.player.getFoodData().getFoodLevel();
			return foodLevel <= hungerSetting.getValue();
		}
	}

	private boolean healthBelowThreshold() {
		float health = MC.player.getHealth();
		return health <= healthSetting.getValue();
	}

	/**
	 * Eating now matters more than fighting: nearly starving, or hurt and the food will actually help (a golden apple,
	 * or hunger too low to regenerate).
	 */
	private boolean urgent() {
		int food = MC.player.getFoodData().getFoodLevel();
		if (food <= 6)
			return true;
		if (!healthBelowThreshold())
			return false;
		if (food < 18)
			return true;
		int slot = findFoodSlot();
		if (slot < 0)
			return false;
		FoodProperties best = MC.player.getInventory().getItem(slot).get(DataComponents.FOOD);
		return best != null && best.canAlwaysEat();
	}

	/**
	 * Inventory slot of the best food (0-8 hotbar, 9-35 inventory, 40 offhand), or -1. With full hunger only golden
	 * apples can be eaten.
	 */
	private int findFoodSlot() {
		boolean hungry = MC.player.getFoodData().needsFood();
		int best = -1;
		int bestScore = -1;
		// Offhand and hotbar come first, so they win ties.
		for (int n = 0; n <= 36; n++) {
			int i = n == 0 ? Inventory.SLOT_OFFHAND : n - 1;
			// Fetching from the inventory needs it to be closed.
			if (i >= 9 && i < 36 && (Priority.containerOpen() || bestScore >= 0))
				continue;
			ItemStack stack = MC.player.getInventory().getItem(i);
			FoodProperties food = stack.getItem().components().get(DataComponents.FOOD);
			if (food == null || (!hungry && !food.canAlwaysEat()) || MC.player.getCooldowns().isOnCooldown(stack))
				continue;
			Item item = stack.getItem();
			int score = food.nutrition();
			if (item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE) {
				// Keep golden apples for emergencies unless they are prioritized.
				score = prioritizeGapples.getValue() ? (item == Items.ENCHANTED_GOLDEN_APPLE ? 101 : 100) : 0;
			}
			if (score > bestScore) {
				best = i;
				bestScore = score;
			}
		}
		return best;
	}

	/** Swaps an inventory stack into the hotbar and returns the hotbar slot it landed in. */
	private int fetch(int slot) {
		Inventory inventory = MC.player.getInventory();
		int hotbar = inventory.getSelectedSlot();
		for (int i = 0; i < 9; i++) {
			if (inventory.getItem(i).isEmpty()) {
				hotbar = i;
				break;
			}
		}
		MC.gameMode.handleContainerInput(MC.player.inventoryMenu.containerId, slot, hotbar, ContainerInput.SWAP, MC.player);
		borrowedFrom = slot;
		borrowedTo = hotbar;
		return hotbar;
	}

	private void giveBack() {
		if (borrowedFrom != -1 && !Priority.containerOpen())
			MC.gameMode.handleContainerInput(MC.player.inventoryMenu.containerId, borrowedFrom, borrowedTo,
					ContainerInput.SWAP, MC.player);
		borrowedFrom = -1;
	}

	private boolean usingFood() {
		return MC.player.isUsingItem() && MC.player.getUseItem().has(DataComponents.FOOD);
	}

	private void stopEating() {
		if (!isEating)
			return;
		isEating = false;
		MC.options.keyUse.setDown(false);
		giveBack();
		if (swapBack.getValue() && previousSlot != -1)
			MC.player.getInventory().setSelectedSlot(previousSlot);
		previousSlot = -1;
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.gameMode == null || MC.player.isSpectator())
			return;
		// Finish a bite once started, even if health has recovered in the meantime.
		if (isEating && usingFood()) {
			Priority.claim(urgent() ? Priority.SURVIVE : Priority.EAT, 2);
			MC.options.keyUse.setDown(true);
			return;
		}
		int slot = shouldEat() || healthBelowThreshold() ? findFoodSlot() : -1;
		// An ordinary meal waits until a fight is over.
		if (slot == -1 || !urgent() && Priority.blocked(Priority.EAT)) {
			stopEating();
			return;
		}
		Priority.claim(urgent() ? Priority.SURVIVE : Priority.EAT, 2);
		if (MC.gameMode.isDestroying())
			MC.gameMode.stopDestroyBlock();
		if (!isEating) {
			CombatHand.giveBack();
			previousSlot = MC.player.getInventory().getSelectedSlot();
			isEating = true;
		}
		// Busy with a bow or shield: wait for it.
		if (MC.player.isUsingItem())
			return;

		InteractionHand hand = InteractionHand.MAIN_HAND;
		if (slot == Inventory.SLOT_OFFHAND) {
			hand = InteractionHand.OFF_HAND;
		} else {
			if (slot >= 9) {
				giveBack();
				slot = fetch(slot);
			}
			MC.player.getInventory().setSelectedSlot(slot);
		}
		// Use the item directly: a plain right-click would open the chest or villager under the crosshair instead.
		MC.gameMode.useItem(MC.player, hand);
		// Holding the key keeps the game from cancelling the bite.
		MC.options.keyUse.setDown(MC.player.isUsingItem());
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}
}
