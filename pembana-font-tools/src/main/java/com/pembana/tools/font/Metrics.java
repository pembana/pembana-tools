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
 * Read horizontal and vertical glyph advances and side bearings.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Metrics {

	private final Bytes hmtx;

	private final int full;

	private final int glyphCount;


	Metrics(Bytes hhea, Bytes hmtx, int glyphCount) {
		this.hmtx = hmtx;
		this.full = Math.min(hhea.u16(34), hmtx.length() / 4);
		this.glyphCount = glyphCount;
		if (this.full == 0) {
			throw new IllegalArgumentException("font has no widths");
		}
	}

	/**
	 * Read the optional vertical metrics.
	 * @param tables the source font tables
	 * @param glyphCount number of glyphs in the font
	 * @return the metrics, or null if unavailable
	 */
	static @Nullable Metrics heights(Tables tables, int glyphCount) {
		Bytes vhea = tables.get("vhea");
		Bytes vmtx = tables.get("vmtx");
		return (vhea == null || vmtx == null || vhea.u16(34) == 0 || vmtx.length() < 4) ? null :
				new Metrics(vhea, vmtx, glyphCount);
	}

	int glyphCount() {
		return this.glyphCount;
	}

	/**
	 * Read the advance, reusing the final full metric for subsequent glyphs.
	 * @param glyph the glyph index
	 * @return the advance in font units
	 */
	int advance(int glyph) {
		return (glyph >= this.glyphCount) ? 0 : this.hmtx.u16(4 * Math.min(glyph, this.full - 1));
	}

	/**
	 * Read the leading side bearing for the writing direction.
	 * @param glyph the glyph index
	 * @return the left or top side bearing in font units
	 */
	int leftBearing(int glyph) {
		int at = (glyph < this.full) ? 4 * glyph + 2 : 4 * this.full + 2 * (glyph - this.full);
		return (at + 2 > this.hmtx.length()) ? 0 : this.hmtx.i16(at);
	}

}
