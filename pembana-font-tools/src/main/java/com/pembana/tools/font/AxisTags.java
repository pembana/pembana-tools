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
 * Standard OpenType variation axis tags for use with {@link StaticFont#getAxes()}.
 * Use the named methods on {@link StaticFont.StyleBuilder} for standard axes
 * and {@link StaticFont.StyleBuilder#axis(String, double) axis(tag, value)}
 * for custom tags. These constants also work as keys in coordinate maps.
 *
 * @author Gunnar Hillert
 * @since 1.0
 * @see StaticFont#style()
 * @see <a href="https://learn.microsoft.com/en-us/typography/opentype/spec/dvaraxisreg">OpenType axis registry</a>
 */
public final class AxisTags {

	/** Stroke weight, with 400 for regular and 700 for bold. */
	public static final String WEIGHT = "wght";

	/** Width as a percentage of the normal width. */
	public static final String WIDTH = "wdth";

	/** Italic selection, with 0 for upright and 1 for italic. */
	public static final String ITALIC = "ital";

	/** Slant in counterclockwise degrees from upright. */
	public static final String SLANT = "slnt";

	/** Intended text size in typographic points. */
	public static final String OPTICAL_SIZE = "opsz";


	/** Access the tags directly through the constants. */
	private AxisTags() {
	}

}
