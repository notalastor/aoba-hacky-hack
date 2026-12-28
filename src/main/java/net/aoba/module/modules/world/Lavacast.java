/*
 * Port of Lavacast from Meteor Rejects (AntiCope). GPL-3.0.
 */
package net.aoba.module.modules.world;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.utils.FindItemResult;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class Lavacast extends Module implements TickListener {

	public Lavacast() {
		super("Lavacast");
		setCategory(Category.of("World"));
		setDescription("Alternates lava and water to build a lavacast.");
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
	}

	private BlockPos target;
	private int height, step, wait;

	@Override
	public void onToggle() {
		target = null;
		step = 0;
		wait = 0;
	}

	@Override
	public void onTick(TickEvent.Pre event) {
	}

	@Override
	public void onTick(TickEvent.Post event) {
		if (MC.player == null || MC.level == null || --wait > 0)
			return;
		if (target == null) {
			if (!(MC.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
				stop("Look at the top of your pillar, then enable.");
				return;
			}
			target = hit.getBlockPos().above();
			height = measureHeight();
			if (height < 5) {
				stop("Build at least 5 blocks up.");
				return;
			}
		}

		// 0: pour lava, 1: take lava, 2: pour water, 3: take water.
		Item item = step == 0 ? Items.LAVA_BUCKET : step == 2 ? Items.WATER_BUCKET : Items.BUCKET;
		FindItemResult found = findInHotbar(item);
		if (found.slot() < 0 || !swap(found.slot(), true)) {
			stop("Need a lava bucket and a water bucket in your hotbar.");
			return;
		}
		// Aim at the pillar's top face: the middle of the air block can be seen past the edge.
		MC.player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atBottomCenterOf(target));
		MC.gameMode.useItem(MC.player, InteractionHand.MAIN_HAND);
		swapBack();

		// Same timing ratios as the original: give each fluid time to flow.
		int[] multiplier = { 40, 8, 4, 1 };
		wait = Math.max(2, height * multiplier[step]);
		step = (step + 1) % 4;
		if (step == 0 && --height < 5)
			stop("Reached the bottom.");
	}

	private int measureHeight() {
		int best = 0;
		for (Direction dir : Direction.Plane.HORIZONTAL) {
			BlockPos pos = target.below().relative(dir);
			int drop = 1;
			while (pos.getY() > MC.level.getMinY() && MC.level.getBlockState(pos).isAir()) {
				pos = pos.below();
				drop++;
			}
			best = Math.max(best, drop);
		}
		return best;
	}

	private void stop(String reason) {
		sendChatMessage("Lavacast: " + reason);
		state.setValue(false);
	}
}
