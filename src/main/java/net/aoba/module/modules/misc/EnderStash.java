package net.aoba.module.modules.misc;

import net.aoba.module.TickModule;
import net.aoba.settings.types.StringSetting;
import net.aoba.utils.player.InteractionUtils;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** One key press: sets down an ender chest and puts your valuables in it. */
public class EnderStash extends TickModule {
	private final StringSetting items = text("items", "Items",
			"shulker_box,netherite_ingot,netherite_scrap,ancient_debris,diamond_block,enchanted_golden_apple,totem_of_undying");
	private BlockPos chest;
	private int ticks, moved;

	public EnderStash() {
		super("EnderStash", "Misc", "Bind a key: places an ender chest and stashes your valuables.");
	}

	@Override
	protected void start() {
		chest = null;
		ticks = moved = 0;
	}

	private boolean valuable(ItemStack stack) {
		if (stack.isEmpty())
			return false;
		String name = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		for (String part : items.getValue().split(","))
			if (!part.isBlank() && name.endsWith(part.trim()))
				return true;
		return false;
	}

	/** An ender chest already in reach, or a free spot beside you for one. */
	private BlockPos findSpot() {
		BlockPos feet = MC.player.blockPosition();
		for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-3, -1, -3), feet.offset(3, 2, 3)))
			if (MC.level.getBlockState(pos).is(Blocks.ENDER_CHEST)
					&& InteractionUtils.inReach(pos, Direction.UP))
				return pos.immutable();
		for (Direction side : Direction.Plane.HORIZONTAL) {
			BlockPos pos = feet.relative(side);
			if (MC.level.getBlockState(pos).canBeReplaced() && MC.level.getBlockState(pos.below()).isSolid()
					&& MC.level.getBlockState(pos.above()).canBeReplaced())
				return pos;
		}
		return null;
	}

	@Override
	protected void tick() {
		if (++ticks > 60) {
			finish("the chest did not open.");
			return;
		}
		if (chest == null) {
			chest = findSpot();
			if (chest == null) {
				finish("no room for an ender chest.");
				return;
			}
		}
		if (MC.gui.screen() instanceof ContainerScreen) {
			var menu = MC.player.containerMenu;
			int own = menu.slots.size() - 36;
			// One stack a tick, from the inventory and hotbar.
			for (int i = own; i < menu.slots.size(); i++) {
				ItemStack stack = menu.slots.get(i).getItem();
				if (!valuable(stack) || stack.is(Items.TOTEM_OF_UNDYING) && i >= menu.slots.size() - 9)
					continue;
				if (moved++ > 40)
					break;
				MC.gameMode.handleContainerInput(menu.containerId, i, 0, ContainerInput.QUICK_MOVE, MC.player);
				ticks = 5;
				return;
			}
			MC.player.closeContainer();
			finish("stashed " + moved + " stacks.");
			return;
		}
		if (!MC.level.getBlockState(chest).is(Blocks.ENDER_CHEST)) {
			int slot = hotbar(s -> s.is(Items.ENDER_CHEST));
			if (slot < 0) {
				finish("no ender chest in the hotbar.");
				return;
			}
			swap(slot, false);
			InteractionUtils.placeBlock(chest, InteractionHand.MAIN_HAND);
		} else if (ticks % 5 == 0) {
			InteractionUtils.interactBlock(new BlockHitResult(Vec3.atCenterOf(chest).add(0, 0.4, 0), Direction.UP,
					chest, false), InteractionHand.MAIN_HAND);
		}
	}
}
