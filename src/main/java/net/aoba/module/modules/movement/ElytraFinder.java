package net.aoba.module.modules.movement;

import java.util.HashSet;
import java.util.Set;

import net.aoba.Aoba;
import net.aoba.module.TickModule;
import net.aoba.module.modules.render.Privacy;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.utils.path.BlockScan;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/** Spots elytra in item frames and end ships. Can fly a widening square until it finds one. */
public class ElytraFinder extends TickModule {
	private final BooleanSetting explore = flag("explore", "Fly And Search", false);
	private final BlockScan ships = new BlockScan(
			state -> state.is(Blocks.DRAGON_WALL_HEAD) || state.is(Blocks.DRAGON_HEAD), 10);
	private final Set<BlockPos> told = new HashSet<>();
	private int leg, originX, originZ, targetX, targetZ;

	public ElytraFinder() {
		super("ElytraFinder", "Movement", "Finds end ships and elytra, optionally flying around to look.");
	}

	@Override
	protected void start() {
		told.clear();
		ships.reset();
		leg = 0;
		if (MC.player != null) {
			originX = targetX = MC.player.getBlockX();
			originZ = targetZ = MC.player.getBlockZ();
		}
	}

	@Override
	protected void stop() {
		ElytraPilot pilot = Aoba.getInstance().moduleManager.elytrapilot;
		if (leg > 0 && pilot.state.getValue())
			pilot.disable();
	}

	private void found(BlockPos pos, String what) {
		for (BlockPos old : told)
			if (old.closerThan(pos, 48))
				return;
		told.add(pos);
		sendChatMessage("ElytraFinder: " + what + " at " + Privacy.coords(pos) + ".");
		if (explore.getValue()) {
			Aoba.getInstance().moduleManager.elytrapilot.flyTo(pos.getX(), pos.getZ());
			Aoba.getInstance().moduleManager.elytrapilot.enable();
			explore.setValue(false);
		}
	}

	@Override
	protected void tick() {
		ships.tick();
		if (MC.level.dimension() == Level.END && !ships.found().isEmpty())
			found(ships.found().get(0), "an end ship");
		for (Entity entity : MC.level.entitiesForRendering())
			if (entity instanceof ItemFrame frame && frame.getItem().is(Items.ELYTRA))
				found(entity.blockPosition(), "an elytra");
		if (!explore.getValue())
			return;
		// A square spiral: each side a little longer than the last.
		if (leg == 0 || Math.hypot(targetX - MC.player.getX(), targetZ - MC.player.getZ()) < 100) {
			int length = 256 * (leg / 2 + 1);
			int[][] turns = { { 1, 0 }, { 0, 1 }, { -1, 0 }, { 0, -1 } };
			targetX += turns[leg % 4][0] * length;
			targetZ += turns[leg % 4][1] * length;
			leg++;
			Aoba.getInstance().moduleManager.elytrapilot.flyTo(targetX, targetZ);
			Aoba.getInstance().moduleManager.elytrapilot.enable();
		}
	}
}
