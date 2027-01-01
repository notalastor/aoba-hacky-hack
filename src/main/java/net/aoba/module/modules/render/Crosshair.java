package net.aoba.module.modules.render;

import net.aoba.Aoba;
import net.aoba.event.events.Render2DEvent;
import net.aoba.event.listeners.Render2DListener;
import net.aoba.gui.theme.Theme;
import net.aoba.module.Category;
import net.aoba.module.Module;
import net.aoba.settings.types.BooleanSetting;
import net.aoba.settings.types.FloatSetting;

/** A crosshair in your client colors, in place of the game's. */
public class Crosshair extends Module implements Render2DListener {
	private final FloatSetting size = FloatSetting.builder().id("crosshair_size").displayName("Length")
			.defaultValue(5f).minValue(2f).maxValue(16f).step(1f).build();
	private final FloatSetting gap = FloatSetting.builder().id("crosshair_gap").displayName("Gap").defaultValue(2f)
			.minValue(0f).maxValue(10f).step(1f).build();
	private final BooleanSetting dot = BooleanSetting.builder().id("crosshair_dot").displayName("Center Dot")
			.defaultValue(true).build();

	public Crosshair() {
		super("Crosshair");
		setCategory(Category.of("Render"));
		setDescription("A custom crosshair in your client colors.");
		addSettings(size, gap, dot);
	}

	@Override
	public void onEnable() {
		Aoba.getInstance().eventManager.AddListener(Render2DListener.class, this);
	}

	@Override
	public void onDisable() {
		Aoba.getInstance().eventManager.RemoveListener(Render2DListener.class, this);
	}

	@Override
	public void onToggle() {
	}

	@Override
	public void onRender(Render2DEvent event) {
		if (MC.gui.screen() != null || !MC.options.getCameraType().isFirstPerson())
			return;
		var renderer = event.getRenderer();
		float x = MC.getWindow().getGuiScaledWidth() / 2f, y = MC.getWindow().getGuiScaledHeight() / 2f;
		float long_ = size.getValue(), space = gap.getValue();
		var one = Theme.solid(Theme.hud(0));
		var two = Theme.solid(Theme.hud(0.5f));
		renderer.drawBox(x - space - long_, y - 0.5f, long_, 1, one);
		renderer.drawBox(x + space, y - 0.5f, long_, 1, two);
		renderer.drawBox(x - 0.5f, y - space - long_, 1, long_, one);
		renderer.drawBox(x - 0.5f, y + space, 1, long_, two);
		if (dot.getValue())
			renderer.drawBox(x - 0.5f, y - 0.5f, 1, 1, one);
	}
}
