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

/**
 * Named weights for {@link StaticFont.StyleBuilder#weight(FontWeight)}.
 * For example, {@code font.style().weight(FontWeight.BOLD).build()} exports
 * a bold face when the font supports weight 700. Use
 * {@link StaticFont.StyleBuilder#weight(double)} for intermediate values.
 *
 * @author Gunnar Hillert
 * @since 1.0
 * @see AxisTags#WEIGHT
 * @see <a href="https://learn.microsoft.com/en-us/typography/opentype/spec/os2#usweightclass">OpenType weight classes</a>
 */
public enum FontWeight {

	/** Thin (100). */
	THIN(100),

	/** Extra light (200). */
	EXTRA_LIGHT(200),

	/** Light (300). */
	LIGHT(300),

	/** Regular (400). */
	REGULAR(400),

	/** Medium (500). */
	MEDIUM(500),

	/** Semi-bold (600). */
	SEMI_BOLD(600),

	/** Bold (700). */
	BOLD(700),

	/** Extra bold (800). */
	EXTRA_BOLD(800),

	/** Black (900). */
	BLACK(900);

	/** Numeric coordinate for the weight axis. */
	private final int value;


	FontWeight(int value) {
		this.value = value;
	}

	/**
	 * Return the numeric weight for use in a coordinate map.
	 * @return the OpenType weight coordinate
	 */
	public int getValue() {
		return this.value;
	}

}
