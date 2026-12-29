/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.module.modules.world;

import net.aoba.utils.player.Priority;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Item;
import net.minecraft.world.InteractionHand;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.aoba.Aoba;
import net.aoba.event.events.TickEvent.Post;
import net.aoba.event.events.TickEvent.Pre;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.AntiCheat;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.FloatSetting;

public class AutoFarm extends Module implements TickListener {

	private final FloatSetting radius = FloatSetting.builder().id("autofarm_radius").displayName("Radius")
			.description("Radius").defaultValue(5f).minValue(0f).maxValue(15f).step(1f).build();

	private enum ItemKind {
		SEED, WART, BONE_MEAL
	}

	private int delay = 0;

	public AutoFarm() {
		super("AutoFarm");
		setCategory(Category.of("World"));
		setDescription("Automatically plants, fertilizes, and harvests crops.");
		addSetting(radius);

		setDetectable(
		    AntiCheat.NoCheatPlus,
		    AntiCheat.Vulcan,
		    AntiCheat.AdvancedAntiCheat,
		    AntiCheat.Verus,
		    AntiCheat.Grim,
		    AntiCheat.Matrix,
		    AntiCheat.Negativity,
		    AntiCheat.Karhu
		);
	}

	public void setRadius(int radius) {
		this.radius.setValue((float) radius);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onTick(Pre event) {
		if (Priority.containerOpen() || MC.player.isUsingItem() || Priority.blocked(Priority.WORK))
			return;
		if (delay > 0) {
			delay--;
			return;
		}
		int rad = radius.getValue().intValue();
		double reach = MC.player.blockInteractionRange();
		Vec3 eyes = MC.player.getEyePosition();
		BlockPos center = MC.player.blockPosition();
		// One action per tick: harvest first, then replant, then bone meal.
		BlockPos plant = null;
		ItemKind plantKind = null;
		BlockPos grow = null;
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-rad, -2, -rad), center.offset(rad, 1, rad))) {
			if (Vec3.atCenterOf(pos).distanceTo(eyes) > reach)
				continue;
			BlockState state = MC.level.getBlockState(pos);
			Block block = state.getBlock();
			boolean ripe = block instanceof CropBlock c && c.isMaxAge(state)
					|| block instanceof NetherWartBlock && state.getValue(NetherWartBlock.AGE) >= 3;
			if (ripe) {
				MC.gameMode.startDestroyBlock(pos.immutable(), Direction.UP);
				MC.player.swing(InteractionHand.MAIN_HAND, MC.player.getMainHandItem().getAttackAnimation(), false);
				delay = 1;
				return;
			}
			if (plant == null && (block instanceof FarmlandBlock || block == Blocks.SOUL_SAND)
					&& MC.level.getBlockState(pos.above()).isAir()) {
				ItemKind kind = block == Blocks.SOUL_SAND ? ItemKind.WART : ItemKind.SEED;
				if (findSlot(kind) != -1) {
					plant = pos.immutable();
					plantKind = kind;
				}
			}
			if (grow == null && block instanceof CropBlock crop && !crop.isMaxAge(state))
				grow = pos.immutable();
		}
		if (plant != null) {
			use(plant, findSlot(plantKind));
		} else if (grow != null) {
			int meal = findSlot(ItemKind.BONE_MEAL);
			if (meal != -1)
				use(grow, meal);
		}
	}

	private int findSlot(ItemKind kind) {
		for (int i = 0; i < 9; i++) {
			Item item = MC.player.getInventory().getItem(i).getItem();
			boolean match = switch (kind) {
			case SEED -> item == Items.WHEAT_SEEDS || item == Items.CARROT || item == Items.POTATO
					|| item == Items.BEETROOT_SEEDS;
			case WART -> item == Items.NETHER_WART;
			case BONE_MEAL -> item == Items.BONE_MEAL;
			};
			if (match)
				return i;
		}
		return -1;
	}

	private void use(BlockPos pos, int slot) {
		int previous = MC.player.getInventory().getSelectedSlot();
		MC.player.getInventory().setSelectedSlot(slot);
		BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false);
		MC.gameMode.useItemOn(MC.player, InteractionHand.MAIN_HAND, hit);
		MC.player.getInventory().setSelectedSlot(previous);
		delay = 2;
	}

	@Override
	public void onTick(Post event) {
	}
}
