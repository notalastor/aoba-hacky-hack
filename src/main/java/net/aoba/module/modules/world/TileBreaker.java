/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.module.modules.world;

import net.aoba.utils.player.Priority;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import java.util.ArrayList;

import net.aoba.Aoba;
import net.aoba.event.events.Render3DEvent;
import net.aoba.event.events.TickEvent.Post;
import net.aoba.event.events.TickEvent.Pre;
import net.aoba.event.listeners.Render3DListener;
import net.aoba.event.listeners.TickListener;
import net.aoba.gui.colors.Color;
import net.aoba.module.AntiCheat;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.rendering.shaders.Shader;
import net.aoba.settings.types.ShaderSetting;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;

public class TileBreaker extends Module implements TickListener, Render3DListener {

	private final FloatSetting radius = FloatSetting.builder().id("tilebreaker_radius").displayName("Radius")
			.description("Radius").defaultValue(5f).minValue(0f).maxValue(15f).step(1f).build();

	private final ShaderSetting color = ShaderSetting.builder().id("tilebreaker_color").displayName("Color")
			.description("Color").defaultValue(Shader.solid(new Color(0f, 1f, 1f, 1f))).build();

	public TileBreaker() {
		super("TileBreaker");
		setCategory(Category.of("World"));
		setDescription("Destroys blocks that can be instantly broken around the player.");


		addSetting(color);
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
		Aoba.getInstance().eventManager.RemoveListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(Render3DListener.class, this);
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
	}

	@Override
	public void onToggle() {
	}

	/** Breaks in one hit, without wrecking farms or setting anything off. */
	private boolean isTarget(BlockPos pos) {
		BlockState state = MC.level.getBlockState(pos);
		Block block = state.getBlock();
		if (state.isAir() || block instanceof LiquidBlock || block == Blocks.TNT || block instanceof StemBlock
				|| block instanceof AttachedStemBlock)
			return false;
		if (block instanceof CropBlock crop && !crop.isMaxAge(state))
			return false;
		if (block instanceof NetherWartBlock && state.getValue(NetherWartBlock.AGE) < 3)
			return false;
		return state.getDestroySpeed(MC.level, pos) == 0;
	}

	private final List<BlockPos> targets = new ArrayList<>();

	@Override
	public void onRender(Render3DEvent event) {
		for (BlockPos pos : targets)
			event.getRenderer().drawBox(new AABB(pos), color.getValue(), 1.0f);
	}

	@Override
	public void onTick(Pre event) {
		targets.clear();
		int rad = radius.getValue().intValue();
		Vec3 eyes = MC.player.getEyePosition();
		double reach = MC.player.blockInteractionRange();
		BlockPos center = MC.player.blockPosition();
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-rad, -rad, -rad), center.offset(rad, rad, rad)))
			if (Vec3.atCenterOf(pos).distanceTo(eyes) <= reach && isTarget(pos))
				targets.add(pos.immutable());
		if (Priority.containerOpen() || MC.player.isUsingItem() || Priority.blocked(Priority.WORK))
			return;
		// A few per tick, so a field of grass doesn't flood the server.
		for (int i = 0; i < Math.min(8, targets.size()); i++)
			MC.gameMode.startDestroyBlock(targets.get(i), Direction.UP);
	}

	@Override
	public void onTick(Post event) {
	}
}
