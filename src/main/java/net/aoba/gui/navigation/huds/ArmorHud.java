/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.gui.navigation.huds;

import net.aoba.gui.GuiManager;
import net.aoba.gui.UIElement;
import net.aoba.gui.navigation.HudWindow;
import net.aoba.gui.theme.Theme;
import net.aoba.gui.types.Rectangle;
import net.aoba.gui.types.ResizeMode;
import net.aoba.rendering.Renderer2D;
import net.aoba.rendering.shaders.Shader;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** A framed panel with the worn armor and a durability bar for each piece. */
public class ArmorHud extends HudWindow {

	private static final EquipmentSlot[] ARMOR_SLOTS = {
			EquipmentSlot.HEAD,
			EquipmentSlot.CHEST,
			EquipmentSlot.LEGS,
			EquipmentSlot.FEET
	};
	private static final float ROW = 40, WIDTH = 132, HEIGHT = ROW * 4 + 12;
	private static final int LOW = 0xFFFF4040;

	public ArmorHud(int x, int y) {
		super("ArmorHud", x, y, WIDTH, HEIGHT);
		setProperty(UIElement.MinWidthProperty, WIDTH);
		setProperty(UIElement.MaxWidthProperty, WIDTH);
		setProperty(UIElement.MinHeightProperty, HEIGHT);
		setProperty(UIElement.MaxHeightProperty, HEIGHT);
		resizeMode = ResizeMode.None;
	}

	@Override
	public void draw(Renderer2D renderer, float partialTicks) {
		boolean isVisible = getProperty(UIElement.IsVisibleProperty);
		if (isVisible && MC.player != null && wearsArmor()) {
			keepInCorner();
			Rectangle pos = position.getValue();
			float x = pos.x(), y = pos.y();
			// Drawn by the game so that it stays behind the item icons.
			GuiGraphicsExtractor graphics = renderer.getDrawContext();
			graphics.fill((int) x + 2, (int) y + 2, (int) (x + WIDTH) - 2, (int) (y + HEIGHT) - 2,
					Theme.shade(0xC0120508, false));
			frame(renderer, x, y);

			Font font = GuiManager.fontSetting.getValue().getRenderer();
			float row = y + 6;
			for (int i = 0; i < ARMOR_SLOTS.length; i++) {
				if (i > 0)
					renderer.drawBox(x + 12, row, WIDTH - 24, 1, across(x + 12, row, WIDTH - 24, 0x90));
				piece(renderer, graphics, font, MC.player.getItemBySlot(ARMOR_SLOTS[i]), x, row);
				row += ROW;
			}
			Theme.glare(Theme.on(renderer), x + 2, y + 2, WIDTH - 4, HEIGHT - 4, 4, 1, false);
		}

		super.draw(renderer, partialTicks);
	}

	private boolean wearsArmor() {
		for (EquipmentSlot slot : ARMOR_SLOTS)
			if (!MC.player.getItemBySlot(slot).isEmpty())
				return true;
		return false;
	}

	/** The old default spot becomes the bottom corner, and the panel never leaves the window. */
	private void keepInCorner() {
		float lowest = MC.getWindow().getScreenHeight() - HEIGHT * scale() - 8;
		float y = position.getY();
		if (y > lowest || position.getX() == 10 && y == 580)
			position.setY(Math.max(0, lowest));
	}

	private static int tone(float position, int alpha) {
		return (Theme.hud(position) & 0xFFFFFF) | alpha << 24;
	}

	/** A left to right run of the HUD gradient. */
	private static Shader across(float x, float y, float width, int alpha) {
		return Shader.gradient(Theme.color(tone(x + y, alpha)), Theme.color(tone(x + y + width, alpha)), 0);
	}

	private static void frame(Renderer2D renderer, float x, float y) {
		Theme.glow(renderer, x, y, WIDTH, HEIGHT, 8, Theme.hud(y + HEIGHT / 2));
		renderer.drawRoundedBoxOutline(x, y, WIDTH, HEIGHT, 8, 1.5f,
				Shader.gradient(Theme.color(tone(y, 0xB0)), Theme.color(tone(y + HEIGHT, 0xB0)), 90));
		// Corner brackets.
		for (int corner = 0; corner < 4; corner++) {
			boolean right = (corner & 1) != 0, bottom = corner > 1;
			float cx = right ? x + WIDTH - 5 : x + 5, cy = bottom ? y + HEIGHT - 5 : y + 5;
			Shader color = Theme.solid(Theme.hud(cx + cy));
			Theme.glow(renderer, right ? cx - 12 : cx, bottom ? cy - 2 : cy, 12, 2, 1, Theme.hud(cx + cy));
			Theme.glow(renderer, right ? cx - 2 : cx, bottom ? cy - 12 : cy, 2, 12, 1, Theme.hud(cx + cy));
			renderer.drawBox(right ? cx - 12 : cx, bottom ? cy - 2 : cy, 12, 2, color);
			renderer.drawBox(right ? cx - 2 : cx, bottom ? cy - 12 : cy, 2, 12, color);
		}
	}

	private static void piece(Renderer2D renderer, GuiGraphicsExtractor graphics, Font font, ItemStack stack, float x,
			float y) {
		if (stack.isEmpty())
			return;
		graphics.pose().pushMatrix();
		graphics.pose().translate(x + 11, y + 5);
		graphics.pose().scale(1.875f, 1.875f);
		graphics.item(stack, 0, 0);
		graphics.pose().popMatrix();

		float left = stack.isDamageableItem()
				? (float) (stack.getMaxDamage() - stack.getDamageValue()) / stack.getMaxDamage()
				: 1;
		boolean low = left < 0.2f;
		float bx = x + 50, by = y + 26, bw = WIDTH - 62;
		String percent = Math.round(left * 100) + "%";
		Theme.glowText(renderer, percent, bx, y + 5, low ? LOW : Theme.hud(bx + y), font);

		renderer.drawRoundedBox(bx, by, bw, 7, 3, Theme.solid(0xC0000000));
		float fill = Math.max(4, bw * left);
		Theme.glow(renderer, bx, by, fill, 7, 3, low ? LOW : Theme.hud(bx + fill / 2 + y));
		renderer.drawRoundedBox(bx, by, fill, 7, 3, low ? Theme.solid(LOW) : across(bx, y, fill, 0xFF));
		renderer.drawRoundedBoxOutline(bx - 1, by - 1, bw + 2, 9, 4, 1, Theme.solid(tone(bx + y, 0x80)));
	}
}
