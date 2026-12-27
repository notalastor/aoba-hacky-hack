/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.module.modules.misc;

import net.aoba.event.listeners.TickListener;
import net.aoba.event.events.TickEvent;
import net.aoba.Aoba;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

public class AutoEat extends Module implements TickListener {
	private int previousSlot = -1;
	private boolean isEating = false;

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

	/** Hotbar slot of the best food, or -1. With full hunger only golden apples can be eaten. */
	private int findFoodSlot() {
		boolean hungry = MC.player.getFoodData().needsFood();
		int best = -1;
		int bestScore = -1;
		for (int i = 0; i < 9; i++) {
			Item item = MC.player.getInventory().getItem(i).getItem();
			FoodProperties food = item.components().get(DataComponents.FOOD);
			if (food == null || (!hungry && !food.canAlwaysEat()))
				continue;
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

	private void stopEating() {
		if (!isEating)
			return;
		isEating = false;
		MC.options.keyUse.setDown(false);
		if (swapBack.getValue() && previousSlot != -1)
			MC.player.getInventory().setSelectedSlot(previousSlot);
		previousSlot = -1;
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.gui.screen() != null)
			return;
		int slot = shouldEat() || healthBelowThreshold() ? findFoodSlot() : -1;
		if (slot == -1) {
			stopEating();
			return;
		}
		if (!isEating) {
			previousSlot = MC.player.getInventory().getSelectedSlot();
			isEating = true;
		}
		// Don't switch away from food that is already being eaten.
		if (!MC.player.isUsingItem())
			MC.player.getInventory().setSelectedSlot(slot);
		MC.options.keyUse.setDown(true);
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}
}
