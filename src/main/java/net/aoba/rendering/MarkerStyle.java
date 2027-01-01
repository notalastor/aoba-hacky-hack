package net.aoba.rendering;

import net.aoba.gui.colors.Color;
import net.aoba.gui.theme.Theme;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.ColorSetting;
import net.aoba.settings.types.FloatSetting;
import net.minecraft.world.phys.AABB;

/** The look of a see-through marker box, editable in its module's settings. */
public final class MarkerStyle {
	private final BooleanSetting clientColor;
	private final ColorSetting color;
	private final FloatSetting fill, outline, width;

	public MarkerStyle(Module module) {
		String id = module.getName().toLowerCase() + "_box_";
		clientColor = BooleanSetting.builder().id(id + "client").displayName("Use Client Colors").defaultValue(true)
				.build();
		color = ColorSetting.builder().id(id + "color").displayName("Box Color")
				.description("Used when client colors are off.").defaultValue(new Color(255, 45, 117, 255)).build();
		fill = number(id + "fill", "Fill Opacity %", 15f, 0f, 100f, 5f);
		outline = number(id + "outline", "Outline Opacity %", 80f, 0f, 100f, 5f);
		width = number(id + "width", "Outline Thickness", 1.5f, 0.5f, 5f, 0.5f);
		module.addSettings(clientColor, color, fill, outline, width);
	}

	private static FloatSetting number(String id, String name, float value, float min, float max, float step) {
		return FloatSetting.builder().id(id).displayName(name).defaultValue(value).minValue(min).maxValue(max)
				.step(step).build();
	}

	private static int opacity(int rgb, float percent) {
		return rgb & 0xFFFFFF | Math.round(percent * 2.55f) << 24;
	}

	public void draw(Renderer3D renderer, AABB box) {
		int rgb = clientColor.getValue() ? Theme.hud(0) : color.getValue().getColorAsInt();
		renderer.drawBox(box, Theme.solid(opacity(rgb, fill.getValue())), Theme.solid(opacity(rgb, outline.getValue())),
				width.getValue());
	}
}
