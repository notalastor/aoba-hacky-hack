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
import net.minecraft.client.gui.Font;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** The worn armor with the durability left on each piece. */
public class ArmorHud extends HudWindow {

	private static final EquipmentSlot[] ARMOR_SLOTS = {
			EquipmentSlot.HEAD,
			EquipmentSlot.CHEST,
			EquipmentSlot.LEGS,
			EquipmentSlot.FEET
	};
	private static final float ROW = 20, WIDTH = 150;

	public ArmorHud(int x, int y) {
		super("ArmorHud", x, y, WIDTH, ROW * 4);
		setProperty(UIElement.MinWidthProperty, WIDTH);
		setProperty(UIElement.MaxWidthProperty, WIDTH);
		setProperty(UIElement.MinHeightProperty, ROW * 4);
		setProperty(UIElement.MaxHeightProperty, ROW * 4);
		resizeMode = ResizeMode.None;
	}

	@Override
	public void draw(Renderer2D renderer, float partialTicks) {
		boolean isVisible = getProperty(UIElement.IsVisibleProperty);
		if (isVisible && MC.player != null) {
			Rectangle pos = position.getValue();
			Font font = GuiManager.fontSetting.getValue().getRenderer();
			float y = pos.y();
			for (EquipmentSlot slot : ARMOR_SLOTS) {
				ItemStack stack = MC.player.getItemBySlot(slot);
				if (!stack.isEmpty()) {
					renderer.drawItem(stack, pos.x() + 1, y + 1);
					if (stack.isDamageableItem()) {
						int left = stack.getMaxDamage() - stack.getDamageValue();
						int percent = (int) Math.round(100.0 * left / stack.getMaxDamage());
						// The number is in the HUD colour, the percentage goes green to red.
						String count = left + "  ";
						Theme.hudText(renderer, count, pos.x() + 22, y + 1, font);
						renderer.drawShadowString(percent + "%", pos.x() + 22 + Theme.width(count, font), y + 1,
								Theme.solid(0xFF000000 | stack.getBarColor()), Theme.solid(Theme.SHADOW), 2, font);
					}
				}
				y += ROW;
			}
		}

		super.draw(renderer, partialTicks);
	}
}
