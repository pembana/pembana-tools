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

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.jspecify.annotations.Nullable;

/**
 * Resolves design coordinates, variation stores, and global metrics for a single
 * instance.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class VariableFace {

	final Tables tables;

	final double[] normalized;

	final Metrics metrics;

	private final @Nullable Glyf outlines;

	private final @Nullable VariationStore widths;

	final @Nullable Metrics vertical;

	private final @Nullable VariationStore heights;

	private final @Nullable VariationStore globals;

	private final Map<String, Double> values;

	private final List<Axis> axes;

	private final StaticFont.Advances policy;


	VariableFace(Tables tables, List<Axis> axes, Map<String, ? extends Number> requested, StaticFont.Advances policy) {
		this.policy = policy;
		this.tables = tables;
		this.axes = axes;
		this.values = validatedValues(axes, requested);
		double[] at = VariationUtils.normalized(axes, tables.get("avar"), this.values);
		this.normalized = (at.length == 0) ? new double[axes.size()] : at;
		this.metrics = new Metrics(tables.need("hhea"), tables.need("hmtx"), tables.need("maxp").u16(4));
		this.vertical = Metrics.heights(tables, this.metrics.glyphCount());
		if (tables.has("vhea") != tables.has("vmtx") || (tables.has("vhea") && this.vertical == null)) {
			throw new IllegalArgumentException("Broken vertical metrics");
		}
		this.heights = metricVariations(tables, "VVAR", at);
		Gvar changes = (at.length > 0 && tables.has("gvar")) ? new Gvar(tables.need("gvar"), at) : null;
		if (tables.has("CFF2")) {
			this.outlines = null;
		}
		else {
			this.outlines = new Glyf(tables.entry("glyf"), tables.need("loca"),
					tables.need("head").u16(50) != 0, this.metrics, this.vertical, changes);
		}
		this.widths = metricVariations(tables, "HVAR", at);
		Bytes mvar = tables.get("MVAR");
		Bytes store = (at.length > 0 && mvar != null) ? mvar.ref16(10) : null;
		this.globals = (store != null) ? new VariationStore(store, at) : null;
	}

	private static Map<String, Double> validatedValues(List<Axis> axes, Map<String, ? extends Number> requested) {
		Map<String, Double> coordinates = new TreeMap<>();
		for (Map.Entry<String, ? extends Number> entry : requested.entrySet()) {
			if (entry.getKey() == null) {
				throw new IllegalArgumentException("Axis tag must not be null");
			}
			if (entry.getValue() == null) {
				throw new IllegalArgumentException("Axis value must not be null");
			}
			Axis axis = axes.stream()
				.filter((valueAxis) -> valueAxis.tag().equals(entry.getKey()))
				.findFirst()
				.orElseThrow(() -> new IllegalArgumentException("Unknown axis " + entry.getKey()));
			double value = entry.getValue().doubleValue();
			if (!Double.isFinite(value) || value < axis.min() || value > axis.max()) {
				throw new IllegalArgumentException("Invalid value for " + axis.tag());
			}
			coordinates.put(axis.tag(), value);
		}
		return coordinates;
	}

	private static @Nullable VariationStore metricVariations(Tables tables, String tag, double[] at) {
		return (at.length > 0 && tables.has(tag)) ? new VariationStore(tables.need(tag).requiredRef32(4), at) : null;
	}

	int glyphCount() {
		return this.metrics.glyphCount();
	}

	Glyf.Points points(int id) {
		if (this.outlines == null) {
			throw new IllegalStateException("TrueType outlines must not be null");
		}
		return this.outlines.instance(id);
	}

	int advance(int id, Glyf.@Nullable Points points) {
		if (points != null && this.tables.has("gvar") &&
				(this.policy == StaticFont.Advances.STATIC || this.widths == null)) {
			int n = points.size();
			return Math.max(0, VariationUtils.round(points.x[n + 1] - points.x[n]));
		}
		return Math.max(0, this.metrics.advance(id) + delta(id, false, 8));
	}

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

	@Nullable String name(int id) {
		return FontNameUtils.find(this.tables.need("name"), id);
	}

	@Nullable String family() {
		String text = name(16);
		return (text != null) ? text : name(1);
	}

	Map<String, Double> axisValues() {
		return this.values;
	}

	private double value(String tag, double fallback) {
		for (Axis axis : this.axes) {
			if (axis.tag().equals(tag)) {
				return this.values.getOrDefault(tag, axis.defaultValue());
			}
		}
		return fallback;
	}

	double weight() {
		return value("wght", this.tables.need("OS/2").u16(4));
	}

	boolean italic() {
		return (this.tables.need("OS/2").u16(62) & 0x201) != 0 || value("ital", 0) >= 0.5 || value("slnt", 0) != 0;
	}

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
