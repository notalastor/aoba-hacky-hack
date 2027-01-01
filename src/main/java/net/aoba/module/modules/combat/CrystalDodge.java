package net.aoba.module.modules.combat;

import net.aoba.module.TickModule;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.utils.entity.DamageUtils;
import net.aoba.utils.player.CombatHand;
import net.aoba.utils.player.InteractionUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Puts a block between you and a crystal or charged anchor that would hurt too much. */
public class CrystalDodge extends TickModule {
	private final FloatSetting limit = number("damage", "Damage Limit", 8f, 2f, 30f, 1f);
	private final BooleanSetting cover = flag("cover", "Place Cover", true);
	private final BooleanSetting step = flag("step", "Step Away", true);
	private boolean walking;

	public CrystalDodge() {
		super("CrystalDodge", "Combat", "Takes cover from crystals and anchors that would badly hurt you.");
	}

	@Override
	protected void stop() {
		release();
		CombatHand.giveBack();
	}

	private void release() {
		if (walking) {
			MC.options.keyDown.setDown(false);
			walking = false;
		}
	}

	/** Where the worst blast near you would come from, or null if none reaches the limit. */
	private Vec3 threat() {
		Vec3 worst = null;
		double limitNow = Math.min(limit.getValue(), MC.player.getHealth() + MC.player.getAbsorptionAmount() - 1);
		double most = limitNow;
		for (Entity entity : MC.level.entitiesForRendering()) {
			if (entity.getType() != EntityTypes.END_CRYSTAL || entity.distanceTo(MC.player) > 8)
				continue;
			float damage = DamageUtils.crystalDamage(MC.player, entity.position());
			if (damage >= most) {
				most = damage;
				worst = entity.position();
			}
		}
		BlockPos center = MC.player.blockPosition();
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-5, -3, -5), center.offset(5, 3, 5))) {
			BlockState state = MC.level.getBlockState(pos);
			if (!state.is(Blocks.RESPAWN_ANCHOR) || state.getValue(RespawnAnchorBlock.CHARGE) == 0
					|| MC.level.dimension() == net.minecraft.world.level.Level.NETHER)
				continue;
			float damage = DamageUtils.anchorDamage(MC.player, Vec3.atCenterOf(pos));
			if (damage >= most) {
				most = damage;
				worst = Vec3.atCenterOf(pos);
			}
		}
		return worst;
	}

	@Override
	protected void tick() {
		CombatHand.tick();
		Vec3 from = threat();
		if (from == null) {
			release();
			return;
		}
		Vec3 to = from.subtract(MC.player.position());
		Direction side = Direction.getApproximateNearest(to.x, 0, to.z);
		BlockPos spot = MC.player.blockPosition().relative(side);
		if (cover.getValue() && !CombatHand.busy() && CombatHand.free(this)
				&& CombatTargets.open(spot, Blocks.OBSIDIAN.defaultBlockState())) {
			int block = hotbar(s -> s.is(Items.OBSIDIAN) || s.is(Items.CRYING_OBSIDIAN) || s.is(Items.GLOWSTONE));
			if (block >= 0 && InteractionUtils.getPlaceSide(spot) != null) {
				CombatHand.claim(this);
				CombatHand.borrow(block);
				InteractionUtils.placeBlock(spot, InteractionHand.MAIN_HAND);
				CombatHand.release(this);
			}
		}
		// Back away only when the blast is in front, and never off a ledge.
		if (step.getValue() && MC.gui.screen() == null) {
			Vec3 look = MC.player.getViewVector(1);
			BlockPos behind = BlockPos.containing(MC.player.position().subtract(look.multiply(1, 0, 1).normalize()));
			if (look.x * to.x + look.z * to.z > 0 && MC.level.getBlockState(behind.below()).isSolid()) {
				MC.options.keyDown.setDown(true);
				walking = true;
			} else
				release();
		}
	}
}
