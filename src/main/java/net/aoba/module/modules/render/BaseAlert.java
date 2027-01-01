package net.aoba.module.modules.render;

import java.util.HashSet;
import java.util.Set;

import net.aoba.module.TickModule;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;
import net.aoba.settings.types.StringSetting;
import net.aoba.utils.ModuleUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.Vec3;

/**
 * After a random teleport (or any long jump), looks for storage and player blocks and says
 * if there is a base. Can keep sending the teleport command until it finds one.
 */
public class BaseAlert extends TickModule {
	private final FloatSetting enough = number("score", "Blocks Needed", 8f, 2f, 60f, 1f);
	private final BooleanSetting roll = flag("roll", "Keep Teleporting", false);
	private final StringSetting command = text("command", "Teleport Command", "rtp");
	private final FloatSetting every = number("every", "Seconds Between", 30f, 10f, 300f, 5f);
	private final Set<BlockPos> told = new HashSet<>();
	private Vec3 last;
	private Object level;
	private int check, wait;

	public BaseAlert() {
		super("BaseAlert", "Render", "Tells you when a random teleport lands you near a base.");
	}

	@Override
	protected void start() {
		told.clear();
		last = null;
		check = 40;
		wait = 20;
	}

	/** Blocks that players put down and the world rarely does. */
	private static boolean counts(String name) {
		return name.contains("shulker_box") || name.equals("ender_chest") || name.equals("hopper")
				|| name.equals("beacon") || name.equals("chest") || name.equals("trapped_chest")
				|| name.equals("barrel") || name.equals("furnace") || name.equals("blast_furnace")
				|| name.equals("smoker") || name.endsWith("_bed") || name.endsWith("_sign")
				|| name.equals("enchanting_table") || name.equals("brewing_stand");
	}

	@Override
	protected void tick() {
		Vec3 now = MC.player.position();
		if (last != null && (MC.level != level || now.distanceTo(last) > 100))
			check = 80; // Give the chunks time to arrive.
		last = now;
		level = MC.level;
		if (check > 0 && --check == 0)
			look();
		else if (check == 0 && MC.player.tickCount % 200 == 0)
			look();
		if (roll.getValue() && check == 0 && --wait <= 0) {
			wait = every.getValue().intValue() * 20;
			MC.player.connection.sendCommand(command.getValue().replaceFirst("^/", ""));
		}
	}

	private void look() {
		int[] count = { 0 };
		boolean[] owned = { false };
		BlockPos[] first = { null };
		ModuleUtils.getTileEntities().forEach(entity -> {
			String name = BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock()).getPath();
			if (!counts(name))
				return;
			count[0]++;
			// Things the world never builds by itself; a mineshaft or trial chamber has none.
			owned[0] |= name.contains("shulker_box") || name.equals("ender_chest") || name.equals("beacon")
					|| name.equals("enchanting_table");
			if (first[0] == null)
				first[0] = entity.getBlockPos();
		});
		if (!owned[0] || count[0] < enough.getValue())
			return;
		for (BlockPos old : told)
			if (old.closerThan(first[0], 200))
				return;
		told.add(first[0]);
		sendChatMessage("BaseAlert: " + count[0] + " player blocks near " + Privacy.coords(first[0]) + ".");
		MC.player.playSound(net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP, 1f, 1f);
		if (roll.getValue()) {
			roll.setValue(false);
			sendChatMessage("BaseAlert: stopped teleporting.");
		}
	}
}
