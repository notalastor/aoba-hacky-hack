/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.module.modules.world;

import net.minecraft.world.level.block.Block;
import java.util.HashSet;

import net.aoba.Aoba;
import net.aoba.event.events.BlockStateEvent;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.events.TickEvent.Post;
import net.aoba.event.events.TickEvent.Pre;
import net.aoba.event.listeners.BlockStateListener;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.colors.Color;
import net.aoba.module.AntiCheat;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.types.BlocksSetting;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.ShaderSetting;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

public class Nuker extends Module implements Render3DListener, TickListener, BlockStateListener {

	private final BooleanSetting creative = BooleanSetting.builder().id("nuker_creative").displayName("Creative")
			.description("Creative").defaultValue(false).build();

	private final ShaderSetting color = ShaderSetting.builder().id("nuker_color").displayName("Color")
			.description("Color").defaultValue(Shader.solid(new Color(0f, 1f, 1f, 1f))).build();

	private final FloatSetting radius = FloatSetting.builder().id("nuker_radius").displayName("Radius")
			.description("Radius").defaultValue(5f).minValue(0f).maxValue(15f).step(1f).build();

	private final BlocksSetting blacklist = BlocksSetting.builder().id("nuker_blacklist").displayName("Blacklist")
			.description("Blocks that will not be broken by Nuker.").defaultValue(new HashSet<Block>()).build();

	private final BooleanSetting keepFloor = BooleanSetting.builder().id("nuker_keep_floor").displayName("Keep Floor")
			.description("Never breaks blocks below your feet.").defaultValue(true).build();

	private BlockPos currentBlockToBreak = null;
	private boolean mining = false;

	public Nuker() {
		super("Nuker");
		setCategory(Category.of("World"));
		setDescription("Destroys blocks around the player.");

		addSetting(creative);
		addSetting(radius);
		addSetting(color);
		addSetting(blacklist);
		addSetting(keepFloor);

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
		stopMining();
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(BlockStateListener.class, this);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		Aoba.getInstance().eventManager.AddListener(BlockStateListener.class, this);
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onRender(Render3DEvent event) {
		if (currentBlockToBreak != null) {
			event.getRenderer().drawBox(new AABB(currentBlockToBreak), color.getValue(),
					1.0f);
		}
	}

	@Override
	public void onBlockStateChanged(BlockStateEvent event) {
	}

	/** True while a survival break is running, so vanilla's "attack released" reset is skipped. */
	public boolean isMining() {
		return mining;
	}

	private void stopMining() {
		boolean was = mining;
		mining = false;
		currentBlockToBreak = null;
		if (was && MC.gameMode != null)
			MC.gameMode.stopDestroyBlock();
	}

	private boolean isTarget(BlockPos pos) {
		BlockState state = MC.level.getBlockState(pos);
		if (state.isAir() || !state.getFluidState().isEmpty() && state.getShape(MC.level, pos).isEmpty())
			return false;
		if (blacklist.getValue().contains(state.getBlock()))
			return false;
		if (keepFloor.getValue() && pos.getY() < MC.player.getBlockY())
			return false;
		// Bedrock and friends can't be broken in survival.
		return MC.player.isCreative() || state.getDestroySpeed(MC.level, pos) >= 0;
	}

	private boolean inRange(BlockPos pos) {
		double range = Math.min(radius.getValue() + 1, MC.player.blockInteractionRange());
		return Vec3.atCenterOf(pos).distanceTo(MC.player.getEyePosition()) <= range;
	}

	private BlockPos getNextBlock() {
		int rad = radius.getValue().intValue();
		Vec3 eyes = MC.player.getEyePosition();
		BlockPos center = MC.player.blockPosition();
		BlockPos best = null;
		double bestDistance = Double.MAX_VALUE;
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-rad, -rad, -rad), center.offset(rad, rad, rad))) {
			double distance = Vec3.atCenterOf(pos).distanceToSqr(eyes);
			if (distance < bestDistance && inRange(pos) && isTarget(pos)) {
				best = pos.immutable();
				bestDistance = distance;
			}
		}
		return best;
	}

	@Override
	public void onTick(Pre event) {
		if (MC.gui.screen() != null) {
			stopMining();
			return;
		}
		if (creative.getValue()) {
			int range = (int) (Math.floor(radius.getValue()) + 1);
			int sent = 0;
			for (BlockPos blockPos : BlockPos.withinManhattan(MC.player.blockPosition().above(), range)) {
				if (!isTarget(blockPos))
					continue;
				BlockPos pos = blockPos.immutable();
				MC.player.connection.send(new ServerboundPlayerActionPacket(Action.START_DESTROY_BLOCK, pos, Direction.NORTH));
				// Capped so a big radius doesn't flood the connection.
				if (++sent >= 64)
					break;
			}
			if (sent > 0)
				MC.player.swing(InteractionHand.MAIN_HAND, MC.player.getMainHandItem().getAttackAnimation(), false);
			return;
		}
		if (currentBlockToBreak == null || !isTarget(currentBlockToBreak) || !inRange(currentBlockToBreak)) {
			currentBlockToBreak = getNextBlock();
			mining = false;
			if (currentBlockToBreak == null)
				return;
		}
		if (mining)
			MC.gameMode.continueDestroyBlock(currentBlockToBreak, Direction.UP);
		else
			mining = MC.gameMode.startDestroyBlock(currentBlockToBreak, Direction.UP);
		MC.player.swing(InteractionHand.MAIN_HAND, MC.player.getMainHandItem().getAttackAnimation(), false);
	}

	@Override
	public void onTick(Post event) {

	}
}
