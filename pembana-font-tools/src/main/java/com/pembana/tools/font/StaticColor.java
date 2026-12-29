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

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * Resolve the colors, gradients and visible areas of color glyphs at the selected
 * settings. Each drawing instruction in the COLR table is called a paint. Paints can
 * refer to one another, and different glyphs can share them. Glyph numbers and
 * palette entries keep their original order.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class StaticColor {

	/** Original color drawing instructions, kept intact while the copy is rewritten. */
	private final Bytes colr;

	/** Editable copy that will contain the colors and shapes at the chosen settings. */
	private final ByteBuffer out;

	/** Changes to color, position and shape at the selected axis values. */
	private final VariationStore store;

	/** Optional mapping from color field indices to entries in the variation store. */
	private final @Nullable Bytes map;

	/** Locations of paint instructions still to visit, including shared ones. */
	private final ArrayDeque<Integer> paints = new ArrayDeque<>();

	/** First byte beyond the data to keep, initially just past the version 1 header. */
	private int end = 34;


	/**
	 * Prepare to replace variable paint instructions with fixed ones at the same offsets.
	 * @param colr original color table
	 * @param normalized selected axis coordinates relative to their defaults
	 * @param copy writable copy of the original table
	 */
	private StaticColor(Bytes colr, double[] normalized, byte[] copy) {
		this.colr = colr;
		this.out = ByteBuffer.wrap(copy);
		this.store = new VariationStore(colr.from(colr.u32(30)), normalized);
		this.map = colr.ref32(26);
	}

	/**
	 * Preserve the palette and color layers, resolving any variable colors, gradients and
	 * clipping regions for the selected face.
	 * @param source original font tables
	 * @param normalized normalized axis settings
	 * @param out tables to include in the exported font
	 */
	static void freeze(Tables source, double[] normalized, Map<String, byte[]> out) {
		for (String tag : new String[] { "CPAL", "COLR" }) {
			Bytes data = source.get(tag);
			if (data == null) {
				continue;
			}
			byte[] copy = new byte[data.length()];
			data.copyTo(copy, 0);
			if (tag.equals("COLR")) {
				if (data.u16(0) > 1) {
					throw new IllegalArgumentException("Unsupported COLR version");
				}
				if (data.u16(0) == 1 && data.u32(30) != 0) {
					copy = new StaticColor(data, normalized, copy).freeze();
				}
			}
			out.put(tag, copy);
		}
	}

	/**
	 * Check that a record fits and retain its original location so several glyphs can still
	 * share the same paint instruction.
	 * @param pos record position in the color table
	 * @param size bytes needed by the fixed record
	 */
	private void keep(int pos, int size) {
		this.colr.part(pos, size);
		this.end = Math.max(this.end, pos + size);
	}

	/**
	 * Follow the paint instructions for every glyph and layer, visiting shared instructions
	 * once. Remove the references to variation data when all values are fixed.
	 * @return the color table through the last retained record
	 */
	private byte[] freeze() {
		// COLR v0 fallbacks can coexist with the v1 graph.
		keep(this.colr.u32(4), 6 * this.colr.u16(2));
		keep(this.colr.u32(8), 4 * this.colr.u16(12));
		// Visiting both lists covers all indirect edges through PaintColrGlyph and
		// PaintColrLayers.
		roots(this.colr.u32(14), 6);
		roots(this.colr.u32(18), 4);
		Set<Integer> seen = new HashSet<>();
		while (!this.paints.isEmpty()) {
			int pos = this.paints.remove();
			if (seen.add(pos)) {
				paint(pos);
			}
		}
		int clips = this.colr.u32(22);
		if (clips != 0) {
			clips(clips);
		}
		this.out.putInt(26, 0).putInt(30, 0);
		return Arrays.copyOf(this.out.array(), this.end);
	}

	/**
	 * Queue the first paint instruction for each glyph or layer in a list.
	 * @param list list position, or zero if absent
	 * @param stride bytes per list entry
	 */
	private void roots(int list, int stride) {
		if (list == 0) {
			return;
		}
		int count = this.colr.u32(list);
		keep(list, 4 + Math.multiplyExact(count, stride));
		for (int i = 1; i <= count; i++) {
			this.paints.add(list + this.colr.u32(list + i * stride));
		}
	}

	/**
	 * Resolve the rectangles that limit which parts of a color glyph are visible.
	 * @param list start of the clipping list
	 */
	private void clips(int list) {
		if (this.colr.u8(list) != 1) {
			throw new IllegalArgumentException("Unsupported COLR clip list");
		}
		int count = this.colr.u32(list + 1);
		keep(list, 5 + Math.multiplyExact(count, 7));
		for (int i = 0; i < count; i++) {
			int box = list + this.colr.u24(list + 9 + i * 7);
			keep(box, 9);
			int format = this.colr.u8(box);
			if (format == 1) {
				continue;
			}
			if (format != 2) {
				throw new IllegalArgumentException("Unsupported COLR clip box");
			}
			this.out.put(box, (byte) 1);
			fields(box + 1, 4, 0);
		}
	}

	/**
	 * Resolve one drawing instruction and queue any other instructions it uses, such as the two
	 * layers of a composite.
	 * @param pos instruction position in the original color table
	 */
	private void paint(int pos) {
		int format = this.colr.u8(pos);
		if (format > 32) {
			throw new IllegalArgumentException("Unsupported COLR paint " + format);
		}
		// Variable formats follow their static counterparts. Formats 1 and 11 stand alone.
		int kind = (format == 1 || format == 11) ? format : format & ~1;
		int size = switch (kind) {
			case 1, 10, 20, 24 -> 6;
			case 2 -> 5;
			case 4, 6 -> 16;
			case 8, 18, 30 -> 12;
			case 11 -> 3;
			case 12 -> 7;
			case 14, 16, 28, 32 -> 8;
			case 22, 26 -> 10;
			default -> throw new IllegalArgumentException("Unsupported COLR paint " + format);
		};
		keep(pos, size);
		boolean variable = kind != format;
		this.out.put(pos, (byte) kind);
		if (kind == 10 || kind >= 12) {
			this.paints.add(pos + this.colr.u24(pos + 1));
		}
		if (kind == 32) {
			this.paints.add(pos + this.colr.u24(pos + 5));
		}
		if (kind == 4 || kind == 6 || kind == 8) {
			colorLine(pos + this.colr.u24(pos + 1), variable);
		}
		if (kind == 12) {
			transform(pos + this.colr.u24(pos + 4), variable);
		}
		else if (format == 3) {
			this.out.putShort(pos + 3, alpha(pos + 3, this.colr.i32(pos + 5), 0));
		}
		else if (variable) {
			fields(pos + 4, (size - 4) / 2, kind);
		}
	}

	/**
	 * Resolve the six numbers that scale, turn and move a drawing.
	 * @param pos position of the transformation matrix
	 * @param variable whether the matrix changes with the axis settings
	 */
	private void transform(int pos, boolean variable) {
		keep(pos, 24);
		if (variable) {
			int base = this.colr.i32(pos + 24);
			for (int i = 0; i < 6; i++) {
				int field = pos + 4 * i;
				long value = this.colr.i32(field) + delta(base, i);
				this.out.putInt(field, Math.toIntExact(value));
			}
		}
	}

	/**
	 * Adjust a series of two-byte values. A radius cannot be negative, while an angle can wrap
	 * around a full turn.
	 * @param pos start of the values
	 * @param count number of fields before the variation index
	 * @param kind static paint format, or zero for a clipping rectangle
	 */
	private void fields(int pos, int count, int kind) {
		int base = this.colr.i32(pos + 2 * count);
		for (int i = 0; i < count; i++) {
			int field = pos + 2 * i;
			boolean radius = kind == 6 && (i == 2 || i == 5);
			boolean angle = ((kind == 24 || kind == 26) && i == 0) || ((kind == 28 || kind == 30) && i < 2);
			long value = (radius ? this.colr.u16(field) : this.colr.i16(field)) + delta(base, i);
			// Angles for rotation and skew are periodic. A wrap of 65536 represents two
			// turns.
			if (!angle && (radius ? (value < 0 || value > 65535) : value != (short) value)) {
				throw new IllegalArgumentException("COLR value outside static range");
			}
			this.out.putShort(field, (short) value);
		}
	}

	/**
	 * Resolve each color's position and opacity along a gradient. Store the results
	 * side by side because a fixed color stop takes fewer bytes than a variable one.
	 * @param line start of the color stop list
	 * @param variable whether the stops depend on the axis settings
	 */
	private void colorLine(int line, boolean variable) {
		int count = this.colr.u16(line + 1);
		keep(line, 3 + 6 * count);
		if (!variable) {
			return;
		}
		// Compact 10-byte VarColorStops into 6-byte ColorStops, reading from the original
		// table.
		for (int i = 0; i < count; i++) {
			int from = line + 3 + 10 * i;
			int to = line + 3 + 6 * i;
			int base = this.colr.i32(from + 6);
			long offset = this.colr.i16(from) + delta(base, 0);
			if (offset != (short) offset) {
				throw new IllegalArgumentException("COLR stop overflow");
			}
			this.out.putShort(to, (short) offset);
			this.out.putShort(to + 2, (short) this.colr.u16(from + 2));
			this.out.putShort(to + 4, alpha(from + 4, base, 1));
		}
	}

	/**
	 * Adjust opacity and keep it between fully transparent and fully opaque.
	 * @param pos position of the original opacity
	 * @param base first variation index for the record
	 * @param index opacity's index within the record
	 * @return opacity on a scale from 0 to 16384
	 */
	private short alpha(int pos, int base, int index) {
		return (short) Math.clamp(this.colr.i16(pos) + delta(base, index), 0, 16384);
	}

	/**
	 * Find the change to one field of a paint or clipping record.
	 * @param base first variation index, or -1 for no changes
	 * @param index field number relative to that index
	 * @return rounded change in the field's stored units
	 */
	private long delta(int base, int index) {
		if (base == -1) {
			return 0;
		}
		long i = Integer.toUnsignedLong(base) + index;
		if (i > 0xFFFFFFFFL) {
			throw new IllegalArgumentException("COLR variation index overflow");
		}
		int entry = (this.map != null) ? (int) Math.min(i, Integer.MAX_VALUE) : (int) i;
		return Math.round(this.store.mapped(this.map, entry));
	}

}
