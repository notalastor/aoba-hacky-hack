package net.aoba.module.modules.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.aoba.Aoba;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.module.TickModule;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.utils.path.BlockScan;
import net.aoba.utils.path.Walker;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/** Finds respawn anchors in loaded chunks, marks them, and can walk over and mine them. */
public class AnchorHunter extends TickModule implements Render3DListener {
	private final BooleanSetting mine = flag("mine", "Walk And Mine", false);
	private final Walker walker = new Walker();
	private final BlockScan scan = new BlockScan(state -> state.is(Blocks.RESPAWN_ANCHOR), 6);
	private final List<BlockPos> told = new ArrayList<>();
	private final List<BlockPos> skipped = new ArrayList<>();
	private final net.aoba.rendering.MarkerStyle style = new net.aoba.rendering.MarkerStyle(this);
	private BlockPos target;

	public AnchorHunter() {
		super("AnchorHunter", "Combat", "Marks respawn anchors around you, and can go and mine them.");
	}

	@Override
	protected void start() {
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		told.clear();
		skipped.clear();
		target = null;
		scan.reset();
	}

	@Override
	protected void stop() {
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		walker.stop();
	}

	@Override
	protected void tick() {
		scan.tick();
		for (BlockPos pos : scan.found())
			if (!told.contains(pos)) {
				told.add(pos);
				sendChatMessage("AnchorHunter: anchor at " + net.aoba.module.modules.render.Privacy.coords(pos) + ".");
			}
		if (!mine.getValue()) {
			walker.stop();
			target = null;
			return;
		}
		if (target != null && !MC.level.getBlockState(target).is(Blocks.RESPAWN_ANCHOR))
			target = null;
		if (target == null) {
			target = scan.found().stream().filter(p -> !skipped.contains(p))
					.min(Comparator.comparingDouble(p -> p.distSqr(MC.player.blockPosition()))).orElse(null);
			if (target == null) {
				walker.stop();
				return;
			}
			walker.mine(target);
		}
		if (walker.tick() == Walker.Status.FAILED) {
			skipped.add(target);
			target = null;
		}
	}

	@Override
	public void onRender(Render3DEvent event) {
		for (BlockPos pos : scan.found())
			style.draw(event.getRenderer(), new AABB(pos));
	}
}
