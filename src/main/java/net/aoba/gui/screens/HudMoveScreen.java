package net.aoba.gui.screens;

import net.aoba.Aoba;
import net.aoba.gui.navigation.HudWindow;
import net.aoba.gui.types.Rectangle;
import net.aoba.utils.types.MouseButton;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Drag the switched-on HUD elements where you want them. */
public class HudMoveScreen extends Screen {
	private final Screen parent;
	private HudWindow dragged;

	public HudMoveScreen(Screen parent) {
		super(Component.literal("Move HUD"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
				.bounds(width / 2 - 50, height / 2 + 10, 100, 20).build());
	}

	/** HUD elements are laid out in window coordinates, screens in GUI-scaled ones. */
	private float scale() {
		var window = minecraft.getWindow();
		float ratio = window.getScreenWidth() > 0 ? (float) window.getWidth() / window.getScreenWidth() : 1;
		return ratio / window.getGuiScale();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		float s = scale();
		for (HudWindow hud : Aoba.getInstance().guiManager.huds) {
			if (!hud.activated.getValue())
				continue;
			Rectangle r = hud.getActualSize();
			int x = (int) (r.x() * s), y = (int) (r.y() * s);
			int w = Math.max(30, (int) (r.width() * s)), h = Math.max(12, (int) (r.height() * s));
			graphics.fill(x, y, x + w, y + h, hud == dragged ? 0x80FF2D75 : 0x40C1121F);
			graphics.fill(x, y, x + w, y + 1, 0xFFE6B422);
			graphics.fill(x, y + h - 1, x + w, y + h, 0xFFE6B422);
			graphics.fill(x, y, x + 1, y + h, 0xFFE6B422);
			graphics.fill(x + w - 1, y, x + w, y + h, 0xFFE6B422);
			graphics.text(font, hud.getID().replace("Hud", ""), x + 3, y + 3, 0xFFF4E9DC, true);
		}
		String help = "Drag the boxes. Esc when done.";
		graphics.text(font, help, (width - font.width(help)) / 2, height / 2 - 10, 0xFFE6B422, true);
		super.extractRenderState(graphics, mouseX, mouseY, delta);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick))
			return true;
		if (event.button() != MouseButton.LEFT)
			return false;
		float s = scale();
		for (HudWindow hud : Aoba.getInstance().guiManager.huds) {
			Rectangle r = hud.getActualSize();
			float x = (float) event.x() / s, y = (float) event.y() / s;
			if (hud.activated.getValue() && x >= r.x() && y >= r.y()
					&& x < r.x() + Math.max(30 / s, r.width()) && y < r.y() + Math.max(12 / s, r.height()))
				dragged = hud;
		}
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (dragged == null)
			return false;
		float s = scale();
		if (dragged instanceof net.aoba.gui.navigation.huds.InputHud)
			net.aoba.gui.navigation.huds.InputHud.dock.setValue(false);
		dragged.position.setX(dragged.position.getX() + (float) dx / s);
		dragged.position.setY(dragged.position.getY() + (float) dy / s);
		keepOnScreen(dragged);
		return true;
	}

	/** A HUD dragged off the window could never be picked up again. */
	private void keepOnScreen(HudWindow hud) {
		var window = minecraft.getWindow();
		Rectangle r = hud.getActualSize();
		float maxX = Math.max(0, window.getWidth() - Math.max(30, r.width()));
		float maxY = Math.max(0, window.getHeight() - Math.max(12, r.height()));
		hud.position.setX(Math.max(0f, Math.min(maxX, hud.position.getX())));
		hud.position.setY(Math.max(0f, Math.min(maxY, hud.position.getY())));
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		dragged = null;
		return super.mouseReleased(event);
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
