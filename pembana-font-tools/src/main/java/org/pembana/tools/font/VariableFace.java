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

package org.pembana.tools.font;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.jspecify.annotations.Nullable;

/**
 * Bring together the shapes, spacing and style information for one choice of font
 * settings. For example, exporting regular and bold text from the same source creates
 * two faces that share the source tables but calculate their own measurements.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class VariableFace {

	/** Decoded source tables used to calculate this face. */
	final Tables tables;

	/** One coordinate per axis on a scale from -1 to 1, with zero at the default. */
	final double[] normalized;

	/** Original horizontal spacing, before applying the selected settings. */
	final Metrics metrics;

	/** Reader for TrueType glyph shapes, absent when the font uses CFF2 curves. */
	private final @Nullable Glyf outlines;

	/** Changes to horizontal spacing at the chosen settings, if supplied by the font. */
	private final @Nullable VariationStore widths;

	/** Original spacing for vertical text, or null for a font without vertical metrics. */
	final @Nullable Metrics vertical;

	/** Changes to vertical spacing at the chosen settings, when available. */
	private final @Nullable VariationStore heights;

	/** Adjustments to measurements that apply to the whole font, such as line spacing. */
	private final @Nullable VariationStore globals;

	/** Settings the caller explicitly chose, in the original units of each axis. */
	private final Map<String, Double> values;

	/** Available axes and their ranges in the order used by the font. */
	private final List<Axis> axes;

	/** Rule for choosing a glyph width when two sources of spacing data are available. */
	private final StaticFont.Advances policy;


	/**
	 * Resolve a set of choices such as weight and width into the coordinates used to draw and
	 * space every glyph in this face.
	 * @param tables decoded source tables
	 * @param axes available axes in font order
	 * @param requested validated settings by axis tag
	 * @param policy rule for selecting horizontal advances
	 */
	VariableFace(Tables tables, List<Axis> axes, Map<String, Double> requested, StaticFont.Advances policy) {
		this.policy = policy;
		this.tables = tables;
		this.axes = axes;
		this.values = requested;
		double[] at = VariationUtils.normalized(axes, tables.get("avar"), this.values);
		this.normalized = (at.length == 0) ? new double[axes.size()] : at;
		Bytes maxp = tables.need("maxp");
		int glyphCount = maxp.u16(4);
		if (glyphCount == 0) {
			throw maxp.invalid(4, "Expected at least one glyph");
		}
		this.metrics = new Metrics(tables.need("hhea"), tables.need("hmtx"), glyphCount);
		this.vertical = Metrics.heights(tables, glyphCount);
		this.heights = metricVariations(tables, "VVAR", at);
		if (tables.has("CFF2")) {
			this.outlines = null;
		}
		else {
			Bytes head = tables.need("head");
			int format = head.u16(50);
			if (format > 1) {
				throw head.invalid(50, "Invalid glyph location format");
			}
			Gvar changes = (at.length > 0 && tables.has("gvar")) ? new Gvar(tables.need("gvar"), at, glyphCount) : null;
			this.outlines = new Glyf(tables.entry("glyf"), tables.need("loca"), format == 1,
					this.metrics, this.vertical, changes);
		}
		this.widths = metricVariations(tables, "HVAR", at);
		Bytes mvar = tables.get("MVAR");
		Bytes store = (at.length > 0 && mvar != null) ? mvar.ref16(10) : null;
		this.globals = (store != null) ? new VariationStore(store, at) : null;
	}

	/**
	 * Reject unknown axes and values outside the ranges the font supports. Leave unspecified
	 * axes out so they can use their defaults.
	 * @param axes available settings and their limits
	 * @param requested values chosen by the caller
	 * @return validated values sorted by tag
	 */
	static Map<String, Double> validatedValues(List<Axis> axes, Map<String, ? extends Number> requested) {
		Map<String, Double> coordinates = new TreeMap<>();
		for (Map.Entry<String, ? extends Number> entry : requested.entrySet()) {
			String tag = StaticFont.requireArgument(entry.getKey(), "Axis tag");
			Number coordinate = StaticFont.requireArgument(entry.getValue(), "Axis value");
			Axis axis = axes.stream()
				.filter((valueAxis) -> valueAxis.tag().equals(tag))
				.findFirst()
				.orElseThrow(() -> new IllegalArgumentException("Unknown axis " + tag));
			double value = coordinate.doubleValue();
			if (!Double.isFinite(value) || value < axis.min() || value > axis.max()) {
				throw new IllegalArgumentException("Invalid value for " + axis.tag());
			}
			coordinates.put(axis.tag(), value);
		}
		return coordinates;
	}

	/**
	 * Locate the adjustments to horizontal or vertical spacing for this face.
	 * @param tables source font tables
	 * @param tag {@code HVAR} for horizontal or {@code VVAR} for vertical spacing
	 * @param at normalized settings, empty for the default face
	 * @return the adjustments, or null if none are needed or available
	 */
	private static @Nullable VariationStore metricVariations(Tables tables, String tag, double[] at) {
		return (at.length > 0 && tables.has(tag)) ? new VariationStore(tables.need(tag).requiredRef32(4), at) : null;
	}

	/**
	 * Count the glyph slots, including those with no visible outline.
	 * @return number of glyphs in the source font
	 */
	int glyphCount() {
		return this.metrics.glyphCount();
	}

	/**
	 * Draw a TrueType glyph at the selected settings, including the extra points that determine
	 * its spacing.
	 * @param id glyph index
	 * @return the positioned points and contour boundaries
	 */
	Glyf.Points points(int id) {
		if (this.outlines == null) {
			throw new IllegalStateException("TrueType outlines must not be null");
		}
		return this.outlines.instance(id);
	}

	/**
	 * Find how far to move the pen after drawing a glyph. Depending on the width policy, use
	 * the distance between its invisible spacing points or adjust the original width.
	 * @param id glyph index
	 * @param points positioned TrueType points, or null for CFF2
	 * @return nonnegative horizontal advance in font units
	 */
	int advance(int id, Glyf.@Nullable Points points) {
		if (points != null && this.tables.has("gvar") &&
				(this.policy == StaticFont.Advances.STATIC || this.widths == null)) {
			int n = points.size();
			return Math.max(0, VariationUtils.round(points.x[n + 1] - points.x[n]));
		}
		return Math.max(0, this.metrics.advance(id) + delta(id, false, 8));
	}

	/**
	 * Find the change to one spacing measurement. Advances can use the glyph index directly
	 * when the font omits a mapping table.
	 * @param id glyph index
	 * @param vert whether to read vertical spacing
	 * @param field byte offset of the desired mapping in the spacing table
	 * @return rounded adjustment in font units, or zero when unavailable
	 */
	int delta(int id, boolean vert, int field) {
		VariationStore store = vert ? this.heights : this.widths;
		if (store == null) {
			return 0;
		}
		Bytes map = this.tables.need(vert ? "VVAR" : "HVAR").ref32(field);
		if (field != 8 && map == null) {
			return 0;
		}
		return VariationUtils.round(store.mapped(map, id));
	}

	/**
	 * Find a readable label in the source font's name table.
	 * @param id numeric name identifier
	 * @return the preferred text, or null if unavailable
	 */
	@Nullable String name(int id) {
		return FontNameUtils.find(this.tables.need("name"), id);
	}

	/**
	 * Prefer the typographic family name and fall back to the older family record.
	 * @return the family name, or null if neither record is available
	 */
	@Nullable String family() {
		String text = name(16);
		return (text != null) ? text : name(1);
	}

	/**
	 * Get the caller's choices for use in style names and flags.
	 * @return explicit settings keyed by axis tag
	 */
	Map<String, Double> axisValues() {
		return this.values;
	}

	/**
	 * Look up a setting, using the axis default when the caller omitted it.
	 * @param tag axis identifier
	 * @param fallback value to use when the font has no such axis
	 * @return the effective setting
	 */
	private double value(String tag, double fallback) {
		for (Axis axis : this.axes) {
			if (axis.tag().equals(tag)) {
				return this.values.getOrDefault(tag, axis.defaultValue());
			}
		}
		return fallback;
	}

	/**
	 * Determine the weight, using the original weight class for fonts without a weight axis.
	 * @return weight for the exported face
	 */
	double weight() {
		return value(AxisTags.WEIGHT, this.tables.need("OS/2").u16(4));
	}

	/**
	 * Check both the original style flags and the selected italic and slant axes.
	 * @return whether to mark this face as italic
	 */
	boolean italic() {
		return (this.tables.need("OS/2").u16(62) & 0x201) != 0 ||
				value(AxisTags.ITALIC, 0) >= 0.5 || value(AxisTags.SLANT, 0) != 0;
	}

	/**
	 * Look up how much a font-wide measurement changes at the selected settings.
	 * @param tag four-character measurement name in {@code MVAR}
	 * @return rounded adjustment in font units, or zero if the measurement is unchanged
	 */
	int change(String tag) {
		if (this.globals == null) {
			return 0;
		}
		Bytes mvar = this.tables.need("MVAR");
		for (int i = 0; i < mvar.u16(8); i++) {
			int rec = 12 + i * mvar.u16(6);
			if (tag.equals(mvar.tag(rec))) {
				return VariationUtils.round(this.globals.delta(mvar.u16(rec + 4), mvar.u16(rec + 6)));
			}
		}
		return 0;
	}

}
