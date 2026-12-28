/*
 * Aoba Hacked Client
 * Copyright (C) 2019-2024 coltonk9043
 *
 * Licensed under the GNU General Public License, Version 3 or later.
 * See <http://www.gnu.org/licenses/>.
 */

package net.aoba.interfaces;

public interface IMultiPlayerGameMode {
	/** Skips the short pause vanilla takes between two broken blocks. */
	void aoba$clearDestroyDelay();

    void aoba$syncSelected();
}