package net.aoba.module.modules.combat;

import java.util.List;

import net.aoba.settings.types.FloatSetting;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Puts cobwebs on the closest player so they cannot run. */
public class AutoWeb extends PlacingModule {
	private final FloatSetting lead = FloatSetting.builder().id("autoweb_lead").displayName("Lead Ticks")
			.description("How far ahead of a running player to put the web. 0 puts it where they are.")
			.defaultValue(3f).minValue(0f).maxValue(8f).step(1f).build();

	public AutoWeb() {
		super("AutoWeb", "Places cobwebs on the closest player.", Items.COBWEB, Blocks.COBWEB.defaultBlockState());
		addSetting(lead);
	}

	@Override
	protected List<BlockPos> spots() {
		AbstractClientPlayer target = CombatTargets.nearest(range.getValue());
		if (target == null)
			return List.of();
		BlockPos now = target.blockPosition();
		if (!MC.level.getBlockState(now).canBeReplaced())
			return List.of(); // Already in a web.
		// Their movement since the last tick; other players report no velocity of their own.
		Vec3 step = target.position().subtract(target.xo, target.yo, target.zo);
		BlockPos ahead = BlockPos.containing(target.position().add(step.x * lead.getValue(), 0, step.z * lead.getValue()));
		return ahead.equals(now) ? List.of(now) : List.of(ahead, now);
	}
}
