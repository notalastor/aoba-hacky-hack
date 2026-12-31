package net.aoba.gui.screens;

import net.aoba.Aoba;
import net.aoba.gui.navigation.HudWindow;
import net.aoba.gui.theme.Theme;
import net.aoba.gui.types.Rectangle;
import net.aoba.utils.types.MouseButton;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Edits the switched-on HUD elements: drag to move, drag the corner square or
 * scroll to resize, right click for the normal size.
 */
public class HudMoveScreen extends Screen {
	private static final int HANDLE = 7;

	private final Screen parent;
	private HudWindow dragged, resized;
	private double grabbedAt;
	private float grabbedSize;

	public HudMoveScreen(Screen parent) {
		super(Component.literal("Edit HUD"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
				.bounds(width / 2 - 50, height / 2 + 14, 100, 20).build());
	}

	/** HUD elements are laid out in window coordinates, screens in GUI-scaled ones. */
	private float scale() {
		var window = minecraft.getWindow();
		float ratio = window.getScreenWidth() > 0 ? (float) window.getWidth() / window.getScreenWidth() : 1;
		return ratio / window.getGuiScale();
	}

	/** The box of an element on this screen; never too small to grab. */
	private int[] box(HudWindow hud) {
		Rectangle r = hud.screenBounds();
		float s = scale();
		// Text elements report a box much narrower than their text.
		int least = r.height() / hud.scale() <= 60 ? (int) (90 * hud.scale()) : 30;
		return new int[] { (int) (r.x() * s), (int) (r.y() * s), Math.max(least, (int) (r.width() * s)),
				Math.max(12, (int) (r.height() * s)) };
	}

	/** The topmost element under the mouse, or null. */
	private HudWindow at(double x, double y) {
		HudWindow found = null;
		for (HudWindow hud : Aoba.getInstance().guiManager.huds) {
			int[] b = box(hud);
			if (hud.activated.getValue() && x >= b[0] && y >= b[1] && x < b[0] + b[2] && y < b[1] + b[3])
				found = hud;
		}
		return found;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		for (HudWindow hud : Aoba.getInstance().guiManager.huds) {
			if (!hud.activated.getValue())
				continue;
			int[] b = box(hud);
			int x = b[0], y = b[1], w = b[2], h = b[3];
			int color = Theme.hud(x * 2 + y);
			graphics.fill(x, y, x + w, y + h, (color & 0xFFFFFF) | (hud == dragged || hud == resized ? 0x60 : 0x28) << 24);
			graphics.fill(x, y, x + w, y + 1, color);
			graphics.fill(x, y + h - 1, x + w, y + h, color);
			graphics.fill(x, y, x + 1, y + h, color);
			graphics.fill(x + w - 1, y, x + w, y + h, color);
			graphics.fill(x + w - HANDLE, y + h - HANDLE, x + w, y + h, color);
			String name = hud.getID().replace("Hud", "") + (hud.scale() == 1 ? "" : " x" + hud.scale());
			graphics.text(font, name, x + 3, y + 3, 0xFFF4E9DC, true);
		}
		String help = "Drag to move. Drag a corner square or scroll to resize. Right click resets size.";
		graphics.text(font, help, (width - font.width(help)) / 2, height / 2, 0xFFF4E9DC, true);
		super.extractRenderState(graphics, mouseX, mouseY, delta);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick))
			return true;
		HudWindow hud = at(event.x(), event.y());
		if (hud == null)
			return false;
		if (event.button() == MouseButton.LEFT) {
			int[] b = box(hud);
			if (event.x() >= b[0] + b[2] - HANDLE && event.y() >= b[1] + b[3] - HANDLE) {
				resized = hud;
				grabbedAt = event.x() + event.y();
				grabbedSize = hud.scale();
			} else
				dragged = hud;
		} else
			resize(hud, 1);
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (resized != null) {
			// Every 40 units pulled outwards is one half step.
			resize(resized, grabbedSize + (float) Math.round((event.x() + event.y() - grabbedAt) / 40) * 0.5f);
			return true;
		}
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

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
		HudWindow hud = at(mouseX, mouseY);
		if (hud == null || vertical == 0)
			return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
		resize(hud, hud.scale() + (vertical > 0 ? 0.5f : -0.5f));
		return true;
	}

	private void resize(HudWindow hud, float size) {
		hud.size.setValue(Math.max(0.5f, Math.min(3f, size)));
		keepOnScreen(hud);
	}

	/** A HUD pushed off the window could never be picked up again. */
	private void keepOnScreen(HudWindow hud) {
		var window = minecraft.getWindow();
		Rectangle r = hud.screenBounds();
		float maxX = Math.max(0, window.getWidth() - Math.max(30, r.width()));
		float maxY = Math.max(0, window.getHeight() - Math.max(12, r.height()));
		hud.position.setX(Math.max(0f, Math.min(maxX, hud.position.getX())));
		hud.position.setY(Math.max(0f, Math.min(maxY, hud.position.getY())));
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		dragged = null;
		resized = null;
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
