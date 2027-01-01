package net.aoba.module.modules.world;

import net.aoba.module.TickModule;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.utils.player.CombatHand;
import net.aoba.utils.player.InteractionUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;

/** Plugs lava next to you, puts out fire with a water bucket, and swims up before you drown. */
public class FluidSafety extends TickModule {
	private final BooleanSetting plug = flag("plug", "Block Lava", true);
	private final BooleanSetting water = flag("water", "Put Out Fire", true);
	private final BooleanSetting air = flag("air", "Surface For Air", true);
	private BlockPos poured;
	private int wait;
	private boolean jumping;

	public FluidSafety() {
		super("FluidSafety", "World", "Blocks off lava, puts out fire and keeps you from drowning.");
	}

	@Override
	protected void start() {
		poured = null;
		wait = 0;
	}

	@Override
	protected void stop() {
		if (jumping)
			MC.options.keyJump.setDown(false);
		jumping = false;
	}

	@Override
	protected void tick() {
		CombatHand.tick();
		if (air.getValue() && MC.player.isUnderWater() && MC.player.getAirSupply() < 100) {
			MC.options.keyJump.setDown(true);
			jumping = true;
		} else if (jumping) {
			MC.options.keyJump.setDown(false);
			jumping = false;
		}
		if (wait > 0) {
			wait--;
			return;
		}
		if (MC.gui.screen() != null)
			return;
		BlockPos feet = MC.player.blockPosition();

		if (water.getValue() && MC.level.dimension() != Level.NETHER && !MC.player.isCreative()) {
			// Take the water back once the fire is out.
			if (poured != null && !MC.player.isOnFire()) {
				int empty = hotbar(s -> s.is(Items.BUCKET));
				if (empty >= 0 && MC.level.getFluidState(poured).getType() == Fluids.WATER)
					bucket(empty, poured);
				poured = null;
				return;
			}
			int full = hotbar(s -> s.is(Items.WATER_BUCKET));
			if (MC.player.isOnFire() && !MC.player.isInWater() && MC.player.onGround() && full >= 0) {
				bucket(full, feet);
				poured = feet;
				wait = 10;
				return;
			}
		}

		if (!plug.getValue())
			return;
		int block = net.aoba.utils.path.Walker.buildingSlot();
		if (block < 0)
			return;
		for (BlockPos base : new BlockPos[] { feet, feet.above() })
			for (Direction side : new Direction[] { Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST,
					Direction.UP }) {
				BlockPos pos = base.relative(side);
				if (!MC.level.getFluidState(pos).getType().isSame(Fluids.LAVA)
						|| InteractionUtils.getPlaceSide(pos) == null)
					continue;
				CombatHand.borrow(block);
				InteractionUtils.placeBlock(pos, InteractionHand.MAIN_HAND);
				wait = 2;
				return;
			}
	}

	private void bucket(int slot, BlockPos at) {
		float pitch = MC.player.getXRot();
		CombatHand.borrow(slot);
		MC.player.setXRot(90);
		useHeld();
		MC.player.setXRot(pitch);
	}
}
