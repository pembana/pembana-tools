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
/*
 * Adapted from Calpano/font-engine at e4ee0022ce7b4ff0bed58d8826c2c30843e64890.
 * Copyright (c) 2026 Max Völkel. Distributed under the MIT License.
 * See META-INF/notices/LICENSE-font-engine and the accompanying notices.
 */

package com.pembana.tools.font;

import org.jspecify.annotations.Nullable;

/**
 * Describe a design axis in user coordinates.
 *
 * @author Gunnar Hillert
 * @since 1.0
 * @param tag the four-character OpenType identifier
 * @param min the inclusive minimum
 * @param defaultValue the value used when the caller omits this axis
 * @param max the inclusive maximum
 * @see StaticFont#getAxes()
 * @see AxisTags
 */
public record Axis(String tag, double min, double defaultValue, double max) {


	/**
	 * Create an axis descriptor with validated finite limits.
	 * @throws IllegalArgumentException for an invalid tag or range
	 */
	public Axis {
		if (!isValidTag(tag)) {
			throw new IllegalArgumentException("Tag must contain four characters");
		}
		if (!Double.isFinite(min) || !Double.isFinite(defaultValue) || !Double.isFinite(max) || min > defaultValue ||
				defaultValue > max) {
			throw new IllegalArgumentException("Invalid range for axis " + tag);
		}
	}

	/**
	 * Check the tag even for callers without nullness analysis.
	 * @param tag the supplied identifier
	 * @return whether the identifier contains four characters
	 */
	private static boolean isValidTag(@Nullable String tag) {
		return tag != null && tag.length() == 4;
	}

}
