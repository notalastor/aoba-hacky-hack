/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.gui.components.widgets;

import net.aoba.gui.theme.VanillaSkin;
import static net.aoba.AobaClient.MC;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

public class AobaButtonWidget extends AbstractButton {
	private Consumer<AobaButtonWidget> pressAction;

	public AobaButtonWidget(int x, int y, int width, int height, Component message) {
		super(x, y, width, height, message);
	}

	public void setPressAction(Consumer<AobaButtonWidget> pressAction) {
		this.pressAction = pressAction;
	}

	@Override
	public void onPress(InputWithModifiers input) {
		if (pressAction != null) {
			pressAction.accept(this);
		}
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput builder) {
	}

	@Override
	protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		VanillaSkin.panel(graphics, getX(), getY(), width, height, isHovered(), !active, width > 40, 1);
		graphics.text(MC.font, getMessage(), getX() + (width - MC.font.width(getMessage())) / 2,
				getY() + (height - 8) / 2, 0xFFF4E9DC, true);
	}
}
