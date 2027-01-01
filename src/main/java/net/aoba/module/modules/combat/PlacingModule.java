package net.aoba.module.modules.combat;

import java.util.List;

import net.aoba.Aoba;
import net.aoba.event.events.TickEvent;
import net.aoba.event.listeners.TickListener;
import net.aoba.module.AntiCheat;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.FloatSetting;
import net.aoba.utils.FindItemResult;
import net.aoba.utils.player.CombatHand;
import net.aoba.utils.player.InteractionUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;

/** A combat module that puts one kind of block, from the hotbar, on a list of spots. */
abstract class PlacingModule extends Module implements TickListener {
	private final Item item;
	private final BlockState block;
	protected final FloatSetting range;
	private final FloatSetting perTick;
	private final FloatSetting delay;
	private int wait;

	protected PlacingModule(String name, String description, Item item, BlockState block) {
		super(name);
		this.item = item;
		this.block = block;
		String id = name.toLowerCase();
		range = FloatSetting.builder().id(id + "_range").displayName("Target Range")
				.description("Only players this close are targeted.").defaultValue(4.5f).minValue(2f).maxValue(8f)
				.step(0.5f).build();
		perTick = FloatSetting.builder().id(id + "_per_tick").displayName("Blocks Per Tick").defaultValue(1f)
				.minValue(1f).maxValue(4f).step(1f).build();
		delay = FloatSetting.builder().id(id + "_delay").displayName("Delay")
				.description("Ticks between placements.").defaultValue(1f).minValue(0f).maxValue(10f).step(1f)
				.build();

		setCategory(Category.of("Combat"));
		setDescription(description);
		addSetting(range);
		addSetting(perTick);
		addSetting(delay);
		setDetectable(AntiCheat.Vulcan, AntiCheat.AdvancedAntiCheat, AntiCheat.Verus, AntiCheat.Grim,
				AntiCheat.Matrix, AntiCheat.Negativity, AntiCheat.Karhu);
	}

	/** Spots that should hold the block, in the order to fill them. */
	protected abstract List<BlockPos> spots();

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(TickListener.class, this);
		wait = 0;
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(TickListener.class, this);
		CombatHand.giveBack();
		CombatHand.release(this);
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onTick(TickEvent.Pre event) {
		if (MC.player == null || MC.level == null || MC.gameMode == null)
			return;
		CombatHand.tick();
		if (wait > 0) {
			wait--;
			return;
		}
		if (CombatHand.busy() || !CombatHand.free(this))
			return;
		FindItemResult found = findInHotbar(item);
		if (!found.found() || !found.isHotbar())
			return;

		int placed = 0;
		for (BlockPos pos : spots()) {
			if (!CombatTargets.open(pos, block))
				continue;
			Direction side = InteractionUtils.getPlaceSide(pos);
			if (side == null || !InteractionUtils.inReach(pos.relative(side), side.getOpposite()))
				continue;
			CombatHand.claim(this);
			CombatHand.borrow(found.slot());
			if (InteractionUtils.placeBlock(pos, InteractionHand.MAIN_HAND)) {
				wait = Math.round(delay.getValue());
				if (++placed >= Math.round(perTick.getValue()))
					break;
			}
		}
		// A placement is over at once, so another module may have the hotbar straight away.
		CombatHand.release(this);
	}

	@Override
	public void onTick(TickEvent.Post event) {
	}
}
