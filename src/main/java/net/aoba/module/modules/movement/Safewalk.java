/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.module.modules.movement;

import net.aoba.module.Category;
import net.aoba.module.Module;

public class Safewalk extends Module {

	public Safewalk() {
		super("Safewalk");
		setCategory(Category.of("Movement"));
		setDescription("Stops you walking off ledges, like sneaking but at full speed.");
	}

	@Override
	public void onDisable() {
	}

	@Override
	public void onEnable() {
	}

	@Override
	public void onToggle() {

	}
}
