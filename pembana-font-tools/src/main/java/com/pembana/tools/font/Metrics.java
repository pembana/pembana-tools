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
 * Read the spacing around glyphs in horizontal or vertical text. The advance is the
 * distance to the next glyph's starting point. The starting bearing is the gap from
 * the current starting point to the drawing. A negative gap means the shape extends
 * back past its starting point.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Metrics {

	/** Spacing records for one writing direction, including any trailing bearings. */
	private final Bytes hmtx;

	/**
	 * Number of records that store both the advance and the gap before the glyph. Later glyphs
	 * reuse the last advance.
	 */
	private final int full;

	/** Total number of glyphs, including those that share an advance. */
	private final int glyphCount;


	/**
	 * Check the full metrics and the trailing bearings for glyphs that share the last advance.
	 * @param hhea horizontal or vertical spacing header
	 * @param hmtx matching spacing records
	 * @param glyphCount number of glyphs in the font
	 */
	Metrics(Bytes hhea, Bytes hmtx, int glyphCount) {
		int count = hhea.u16(34);
		if (count == 0) {
			throw hhea.invalid(34, "Expected at least one metric");
		}
		if (count > glyphCount) {
			throw hhea.invalid(34, "More full metrics than glyphs");
		}
		if (hmtx.length() < 4 * count + 2 * (glyphCount - count)) {
			throw hmtx.invalid(hmtx.length(), "Truncated glyph metrics");
		}
		this.hmtx = hmtx;
		this.full = count;
		this.glyphCount = glyphCount;
	}

	/**
	 * Read the optional vertical metrics.
	 * @param tables the source font tables
	 * @param glyphCount number of glyphs in the font
	 * @return the metrics, or null if unavailable
	 */
	static @Nullable Metrics heights(Tables tables, int glyphCount) {
		if (!tables.has("vhea") && !tables.has("vmtx")) {
			return null;
		}
		return new Metrics(tables.need("vhea"), tables.need("vmtx"), glyphCount);
	}

	/**
	 * Count all glyphs covered by these spacing records.
	 * @return number of glyphs including those sharing the last advance
	 */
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
	 * Read the gap before the drawing, measured from the left or from the top.
	 * @param glyph the glyph index
	 * @return the left or top side bearing in font units
	 */
	int leftBearing(int glyph) {
		int at = (glyph < this.full) ? 4 * glyph + 2 : 4 * this.full + 2 * (glyph - this.full);
		return this.hmtx.i16(at);
	}

}
