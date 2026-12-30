/*
 * Copyright 2026 Pembana Tools contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.pembana.tools.font;

import java.io.IOException;
import java.util.Map;

/**
 * Provide the original TrueType conversion entry point for compatibility.
 * For new code, prepare the font with {@link StaticFont#prepare(byte[])} and
 * use {@link StaticFont#style()} to configure and build a face.
 *
 * @author Gunnar Hillert
 * @since 1.0
 * @see StaticFont.StyleBuilder#build()
 */
public abstract class StaticTrueType {


	/** Retain the original static entry point without creating converter objects. */
	private StaticTrueType() {
	}

	/**
	 * Export a single static font from an existing coordinate map.
	 * @param source the variable font data
	 * @param axes design coordinates keyed by axis tag
	 * @return the static font data
	 * @throws FontFormatException for malformed or unsupported font data
	 * @throws IllegalArgumentException for invalid arguments or exceeded limits
	 * @throws IOException if writing the glyph data fails
	 * @see StaticFont#style()
	 */
	public static byte[] instantiate(byte[] source, Map<String, ? extends Number> axes) throws IOException {
		return StaticFont.instantiate(source, axes);
	}

}
