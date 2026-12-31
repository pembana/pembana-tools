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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * Translate settings such as weight into positions along the font's axes. Each axis
 * is like a slider with a minimum, a default and a maximum defined in {@code fvar}.
 * The optional {@code avar} table lets the designer change how quickly the drawing
 * changes as the slider moves.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
abstract class VariationUtils {

	/** One for all fonts that do not vary, or are at their default. */
	static final double[] NONE = {};


	/** Keep the coordinate calculations independent of any one font. */
	private VariationUtils() {
	}

	/**
	 * Read the adjustable properties and their minimum, default and maximum values.
	 * @param fvar the font's axis definitions
	 * @return axes in the order used by variation data
	 */
	static List<Axis> axes(Bytes fvar) {
		if (fvar.u16(0) != 1) {
			throw fvar.invalid(0, "Unsupported fvar version");
		}
		int start = fvar.u16(4);
		int n = fvar.u16(8);
		int size = fvar.u16(10);
		int instances = fvar.u16(12);
		int instanceSize = fvar.u16(14);
		if (start < 16 || start > fvar.length()) {
			throw fvar.invalid(4, "Invalid axis array offset");
		}
		if (size < 20) {
			throw fvar.invalid(10, "Incomplete axis record");
		}
		// The instance records follow the axes. Check both arrays before reading either.
		long end = start + (long) n * size;
		if (end > fvar.length()) {
			throw fvar.invalid(8, "Truncated axis array");
		}
		if (instances > 0 && instanceSize < 4 + 4 * n) {
			throw fvar.invalid(14, "Incomplete instance record");
		}
		if (end + (long) instances * instanceSize > fvar.length()) {
			throw fvar.invalid(12, "Truncated instance array");
		}
		List<Axis> axes = new ArrayList<>(n);
		Set<String> tags = new HashSet<>();
		for (int i = 0; i < n; i++) {
			int at = start + i * size;
			String tag = fvar.tag(at);
			if (!tags.add(tag)) {
				throw fvar.invalid(at, "Duplicate axis " + tag);
			}
			axes.add(new Axis(tag, fvar.fixed(at + 4), fvar.fixed(at + 8), fvar.fixed(at + 12)));
		}
		return axes;
	}

	/**
	 * Normalize design coordinates and apply the optional axis mapping.
	 * @param axes design axes in font order
	 * @param avar the axis mapping table, if present
	 * @param values requested coordinates by axis tag
	 * @return the normalized coordinates in steps of 1/16384, or {@link #NONE} at the default
	 */
	static double[] normalized(List<Axis> axes, @Nullable Bytes avar, Map<String, Double> values) {
		double[] result = new double[axes.size()];
		for (int i = 0; i < result.length; i++) {
			Axis axis = axes.get(i);
			result[i] = normalizeAxis(axis, values.get(axis.tag()));
		}
		if (avar != null) {
			mapAxes(avar, result);
		}
		boolean varies = false;
		for (int i = 0; i < result.length; i++) {
			result[i] = steps(result[i], 16384);
			varies |= result[i] != 0;
		}
		return varies ? result : NONE;
	}

	/**
	 * Express a setting as a fraction of the distance from the default to the corresponding end
	 * of the range.
	 * @param axis axis limits and default
	 * @param value requested setting, or null for the default
	 * @return a coordinate from -1 to 1, with zero at the default
	 */
	private static double normalizeAxis(Axis axis, @Nullable Double value) {
		double v = (value != null) ? Math.clamp(value, axis.min(), axis.max()) : axis.defaultValue();
		v -= axis.defaultValue();
		double range = (v < 0) ? axis.defaultValue() - axis.min() : axis.max() - axis.defaultValue();
		return (range == 0) ? 0 : steps(v / range, 65536);
	}

	/**
	 * Apply the font designer's mapping so equal steps on an axis can produce unequal changes
	 * in the drawing.
	 * @param avar axis mapping table
	 * @param result normalized coordinates to adjust in place
	 */
	private static void mapAxes(Bytes avar, double[] result) {
		int version = avar.u16(0);
		if (version != 1 && version != 2) {
			throw avar.invalid(0, "Unsupported avar version " + version);
		}
		if (avar.u16(6) != result.length) {
			throw avar.invalid(6, "Axis count does not match fvar");
		}
		int at = 8;
		for (int i = 0; i < result.length; i++) {
			int pairs = avar.u16(at);
			if ((pairs != 0 && pairs < 3) || 2 + 4 * pairs > avar.length() - at) {
				throw avar.invalid(at, "Incomplete axis segment map");
			}
			result[i] = steps(mapped(avar, at + 2, pairs, result[i]), 65536);
			at += 2 + 4 * pairs;
		}
		if (version == 2) {
			move(result, avar.ref32(at), avar.ref32(at + 4));
		}
	}

	/**
	 * Apply the adjustments in version 2 of the {@code avar} table. Calculate them all
	 * from the same starting positions so changing one axis cannot skew the next.
	 * @param at normalized coordinates to update in place
	 * @param map the optional axis index mapping
	 * @param store the optional variation data
	 */
	private static void move(double[] at, @Nullable Bytes map, @Nullable Bytes store) {
		if (store == null) {
			return;
		}
		double[] from = new double[at.length];
		for (int i = 0; i < at.length; i++) {
			from[i] = steps(at[i], 16384);
		}
		VariationStore changes = new VariationStore(store, from);
		for (int i = 0; i < at.length; i++) {
			double moved = at[i] + steps(changes.mapped(map, i) / 16384, 65536);
			at[i] = Math.clamp(moved, -1, 1);
		}
	}

	/**
	 * Round a coordinate to the precision used at this stage of the conversion.
	 * @param v coordinate to round
	 * @param perUnit number of equal steps in one unit
	 * @return nearest representable coordinate, with ties rounded upward
	 */
	private static double steps(double v, int perUnit) {
		return Math.floor(v * perUnit + 0.5) / perUnit;
	}

	/**
	 * Use the two neighboring entries to estimate the mapped position between them.
	 * @param avar axis mapping table
	 * @param at byte offset of the first pair
	 * @param pairs number of input and output pairs
	 * @param v normalized position to map
	 * @return the mapped coordinate, or the original value if there are too few pairs
	 */
	private static double mapped(Bytes avar, int at, int pairs, double v) {
		if (pairs < 2) {
			return v;
		}
		int i = 0;
		while (i < pairs - 1 && avar.f2dot14(at + 4 * i) < v) {
			i++;
		}
		double from = avar.f2dot14(at + 4 * i);
		double to = avar.f2dot14(at + 4 * i + 2);
		if (i == 0 || from == v) {
			return v - from + to;
		}
		double from0 = avar.f2dot14(at + 4 * i - 4);
		double to0 = avar.f2dot14(at + 4 * i - 2);
		return (from == from0) ? to0 : to0 + (to - to0) * (v - from0) / (from - from0);
	}

	/**
	 * Compute the contribution of a single axis to a variation region.
	 * @param v normalized coordinate
	 * @param start lower region boundary
	 * @param peak point of maximum contribution
	 * @param end upper region boundary
	 * @return the contribution factor
	 */
	static double share(double v, double start, double peak, double end) {
		if (peak == 0 || v == peak || start > peak || peak > end || (start < 0 && end > 0)) {
			return 1;
		}
		if (v <= start || v >= end) {
			return 0;
		}
		return (v < peak) ? (v - start) / (peak - start) : (end - v) / (end - peak);
	}

	/**
	 * Round to the nearest integer, taking ties toward positive infinity as HarfBuzz does.
	 * @param v the coordinate
	 * @return the rounded coordinate
	 */
	static int round(double v) {
		return (int) Math.floor(v + 0.5);
	}

}
