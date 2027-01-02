package net.aoba.module.modules.world.printer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * Reads the blueprint Litematica is drawing. Reached by reflection, so the client
 * still runs without Litematica installed.
 */
public final class Litematica {
	/** Corners of one shown region of a placement, lowest and highest. */
	public record Area(BlockPos min, BlockPos max) {
	}

	private static final String BASE = "fi.dy.masa.litematica.";

	private Litematica() {
	}

	public static boolean installed() {
		return FabricLoader.getInstance().isModLoaded("litematica");
	}

	/** The world holding the ghost blocks, at the same positions as the real ones. */
	public static Level world() throws ReflectiveOperationException {
		return (Level) Class.forName(BASE + "world.SchematicWorldHandler").getMethod("getSchematicWorld").invoke(null);
	}

	/** Every placement that is switched on and rendered. */
	public static List<Area> areas() throws ReflectiveOperationException {
		Object manager = Class.forName(BASE + "data.DataManager").getMethod("getSchematicPlacementManager")
				.invoke(null);
		Class<?> required = Class.forName(BASE + "schematic.placement.SubRegionPlacement$RequiredEnabled");
		Object rendered = null;
		for (Object value : required.getEnumConstants())
			if (((Enum<?>) value).name().equals("RENDERING_ENABLED"))
				rendered = value;
		List<Area> areas = new ArrayList<>();
		for (Object placement : (List<?>) call(manager, "getAllSchematicsPlacements")) {
			if (!(boolean) call(placement, "isRenderingEnabled"))
				continue;
			// Not the enclosing box: Litematica only works that one out while it is drawn.
			Map<?, ?> boxes = (Map<?, ?>) placement.getClass().getMethod("getSubRegionBoxes", required).invoke(placement,
					rendered);
			for (Object box : boxes.values()) {
				BlockPos a = (BlockPos) call(box, "getPos1"), b = (BlockPos) call(box, "getPos2");
				if (a != null && b != null)
					areas.add(new Area(BlockPos.min(a, b), BlockPos.max(a, b)));
			}
		}
		return areas;
	}

	/** Litematica's render layer setting, so only the layers on screen get built. */
	public static java.util.function.Predicate<BlockPos> layers() throws ReflectiveOperationException {
		Object range = Class.forName(BASE + "data.DataManager").getMethod("getRenderLayerRange").invoke(null);
		var within = range.getClass().getMethod("isPositionWithinRange", BlockPos.class);
		return pos -> {
			try {
				return (boolean) within.invoke(range, pos);
			} catch (ReflectiveOperationException e) {
				return true;
			}
		};
	}

	private static Object call(Object on, String method) throws ReflectiveOperationException {
		return on.getClass().getMethod(method).invoke(on);
	}
}
