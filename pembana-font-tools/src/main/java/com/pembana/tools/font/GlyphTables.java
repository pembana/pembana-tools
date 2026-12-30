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
 * Reconstruct the {@code glyf} and {@code loca} tables from the separate WOFF2 streams
 * for contours, points, instructions and composite components.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class GlyphTables {

	/** Rebuilt TrueType glyph records, padded so each starts on a four-byte boundary. */
	private final Output glyf;

	/** Four-byte offsets into the rebuilt glyph data, including one final end position. */
	private final Output loca;

	/** Left edge of each shape, used to recover spacing values omitted by WOFF2. */
	private final int[] left;


	/**
	 * Reassemble glyphs from the separate WOFF2 streams for points, components, bounds and
	 * drawing instructions. Record each glyph's location as it is written.
	 * @param table transformed glyph data
	 * @param locaLength original length of the glyph location table
	 * @param maxBytes combined byte budget for the two rebuilt tables
	 */
	GlyphTables(Bytes table, int locaLength, int maxBytes) {
		Stream in = new Stream(table);
		int reserved = in.u16();
		int options = in.u16();
		int n = in.u16();
		if (reserved != 0 || (options & ~1) != 0) {
			throw broken();
		}
		checkLocations(locaLength, n, in.u16());
		int offsets = 4 * (n + 1);
		if (offsets > maxBytes) {
			throw new FontLimits.Exceeded("Restored loca exceeds decoded font limit");
		}
		int[] sizes = new int[7];
		for (int i = 0; i < 7; i++) {
			sizes[i] = in.size();
		}
		Stream[] streams = new Stream[7];
		for (int i = 0; i < 7; i++) {
			streams[i] = in.take(sizes[i]);
		}
		streams[0].at(2 * n);
		this.glyf = new Output(table.length(), maxBytes - offsets);
		this.loca = new Output(offsets);
		int bitmap = ((n + 31) >> 5) * 4;
		boolean[] boxed = flags(streams[5].take(bitmap), n);
		boolean[] overlaps = ((options & 1) == 0) ? new boolean[n] : flags(in, n);
		this.left = new int[n];
		for (int glyph = 0; glyph < n; glyph++) {
			this.loca.i32(this.glyf.size());
			int contours = streams[0].i16();
			if (contours < 0) {
				composite(glyph, boxed[glyph], streams);
			}
			else if (contours > 0) {
				simple(glyph, contours, boxed[glyph], overlaps[glyph], streams);
			}
			else if (boxed[glyph]) {
				throw broken();
			}
			this.glyf.align();
		}
		this.loca.i32(this.glyf.size());
	}

	/**
	 * Report inconsistent WOFF2 outline data.
	 * @return an exception describing the malformed glyphs
	 */
	private static IllegalArgumentException broken() {
		return new FontDataException("glyf", -1, "WOFF2 font has broken outlines");
	}

	/**
	 * Expand a packed set of flags into one yes or no value per glyph.
	 * @param in reader at the first flag byte
	 * @param n number of glyphs
	 * @return flags in glyph order
	 */
	private static boolean[] flags(Stream in, int n) {
		boolean[] flags = new boolean[n];
		int bits = 0;
		for (int i = 0; i < n; i++) {
			if (i % 8 == 0) {
				bits = in.u8();
			}
			flags[i] = (bits & 0x80) != 0;
			bits <<= 1;
		}
		return flags;
	}

	/**
	 * Copy the four edges of a glyph's bounding box and save the left edge for spacing.
	 * @param glyph glyph index
	 * @param in reader at the stored bounds
	 */
	private void box(int glyph, Stream in) {
		this.left[glyph] = in.i16();
		this.glyf.u16(this.left[glyph]);
		for (int i = 0; i < 3; i++) {
			this.glyf.u16(in.u16());
		}
	}

	/**
	 * Rebuild a glyph made from other glyphs, including its required bounds and any
	 * instructions for drawing it on a pixel grid.
	 * @param glyph glyph index
	 * @param boxed whether the file supplies a bounding box
	 * @param streams readers for the separate WOFF2 data streams
	 */
	private void composite(int glyph, boolean boxed, Stream[] streams) {
		if (!boxed) {
			throw broken();
		}
		this.glyf.u16(-1);
		box(glyph, streams[5]);
		Stream in = streams[4];
		int flags;
		boolean program = false;
		do {
			flags = in.u16();
			program |= (flags & 0x100) != 0;
			this.glyf.u16(flags);
			in.copy(Glyf.size(flags) - 2, this.glyf);
		}
		while ((flags & 0x20) != 0);
		if (program) {
			int length = streams[3].short255();
			this.glyf.u16(length);
			streams[6].copy(length, this.glyf);
		}
	}

	/**
	 * Rebuild a glyph drawn as a series of closed paths. Calculate its bounds from the points
	 * when WOFF2 omits them.
	 * @param glyph glyph index
	 * @param contours number of closed paths
	 * @param boxed whether the original bounds are stored
	 * @param overlap whether paths may overlap
	 * @param streams readers for the separate WOFF2 data streams
	 */
	private void simple(int glyph, int contours, boolean boxed, boolean overlap, Stream[] streams) {
		streams[1].at(contours);
		int[] ends = new int[contours];
		int n = 0;
		for (int i = 0; i < contours; i++) {
			n += streams[1].short255();
			ends[i] = n - 1;
		}
		if (n > 0xFFFF) {
			throw broken();
		}
		streams[2].at(n);
		streams[3].at(n);
		int[] dx = new int[n];
		int[] dy = new int[n];
		int[] flags = new int[n];
		int[] box = readPoints(streams, flags, dx, dy);
		this.glyf.u16(contours);
		if (boxed) {
			box(glyph, streams[5]);
		}
		else {
			this.left[glyph] = box[0];
			for (int side : box) {
				this.glyf.u16(side);
			}
		}
		for (int end : ends) {
			this.glyf.u16(end);
		}
		int length = streams[3].short255();
		this.glyf.u16(length);
		streams[6].copy(length, this.glyf);
		writePoints(flags, dx, dy, overlap);
	}

	/**
	 * Decode steps between points and track the outermost positions as the path is drawn.
	 * @param streams the WOFF2 data streams
	 * @param flags destination for flags identifying points on the path
	 * @param dx destination for horizontal steps
	 * @param dy destination for vertical steps
	 * @return left, bottom, right and top edges in that order
	 */
	private static int[] readPoints(Stream[] streams, int[] flags, int[] dx, int[] dy) {
		if (flags.length == 0) {
			return new int[4];
		}
		int x = 0;
		int y = 0;
		int[] box = { Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE };
		for (int i = 0; i < flags.length; i++) {
			int flag = streams[2].u8();
			flags[i] = (flag < 0x80) ? 1 : 0;
			step(flag & 0x7F, streams[3], dx, dy, i);
			x += dx[i];
			y += dy[i];
			box[0] = Math.min(box[0], x);
			box[1] = Math.min(box[1], y);
			box[2] = Math.max(box[2], x);
			box[3] = Math.max(box[3], y);
		}
		return box;
	}

	/**
	 * Write the flags first, followed by all horizontal steps and then all vertical steps, as
	 * TrueType expects.
	 * @param flags point flags to mark if paths overlap
	 * @param dx horizontal steps
	 * @param dy vertical steps
	 * @param overlap whether to mark the first point for overlap
	 */
	private void writePoints(int[] flags, int[] dx, int[] dy, boolean overlap) {
		if (overlap && flags.length > 0) {
			flags[0] |= 0x40;
		}
		for (int i = 0; i < flags.length; i++) {
			this.glyf.write(flags[i] | kind(dx[i], 2, 16) | kind(dy[i], 4, 32));
		}
		for (int d : dx) {
			write(d);
		}
		for (int d : dy) {
			write(d);
		}
	}

	/**
	 * Decode a WOFF2 triplet into the coordinate delta arrays.
	 * @param flag point encoding flag
	 * @param in packed coordinates
	 * @param dx horizontal deltas
	 * @param dy vertical deltas
	 * @param i index of this point
	 */
	private static void step(int flag, Stream in, int[] dx, int[] dy, int i) {
		int x;
		int y;
		int b = in.u8();
		if (flag < 10) {
			x = 0;
			y = ((flag & 14) << 7) + b;
		}
		else if (flag < 20) {
			x = ((flag - 10 & 14) << 7) + b;
			y = 0;
		}
		else if (flag < 84) {
			x = 1 + (flag - 20 & 0x30) + (b >> 4);
			y = 1 + ((flag - 20 & 0x0C) << 2) + (b & 15);
		}
		else if (flag < 120) {
			x = 1 + (((flag - 84) / 12) << 8) + b;
			y = 1 + ((flag - 84) % 12 >> 2 << 8) + in.u8();
		}
		else if (flag < 124) {
			int middle = in.u8();
			x = (b << 4) + (middle >> 4);
			y = ((middle & 15) << 8) + in.u8();
		}
		else {
			x = (b << 8) + in.u8();
			y = in.u16();
		}
		dx[i] = ((flag & 1) == 0) ? -x : x;
		int ySign = (flag < 20) ? 1 : 2;
		dy[i] = ((flag & ySign) == 0) ? -y : y;
	}

	/**
	 * Choose how to represent a coordinate change. A zero step needs no bytes and a small step
	 * stores its sign in the flags.
	 * @param d change since the previous point
	 * @param small flag for a one-byte magnitude
	 * @param same flag for zero or a positive one-byte step
	 * @return bits to add to the point's flags
	 */
	private static int kind(int d, int small, int same) {
		if (d == 0) {
			return same;
		}
		if (d <= -256 || d >= 256) {
			return 0;
		}
		return (d > 0) ? small | same : small;
	}

	/**
	 * Write the magnitude of a small step or the signed value of a large one. The flags already
	 * describe a zero step completely.
	 * @param d change from the previous coordinate
	 */
	private void write(int d) {
		if (d > -256 && d < 256) {
			if (d != 0) {
				this.glyf.write(Math.abs(d));
			}
		}
		else {
			this.glyf.u16(d);
		}
	}

	/**
	 * Get the rebuilt shape data.
	 * @return a copy of the {@code glyf} table
	 */
	byte[] glyf() {
		return this.glyf.toByteArray();
	}

	/**
	 * Get the positions needed to locate the rebuilt shapes.
	 * @return a copy of the {@code loca} table with four-byte offsets
	 */
	byte[] loca() {
		return this.loca.toByteArray();
	}

	/**
	 * Check that the offset table has one entry per glyph plus the final end position.
	 * @param length table length in bytes
	 * @param count number of glyphs
	 * @param format zero for short offsets or one for long offsets
	 */
	private static void checkLocations(int length, int count, int format) {
		if (format > 1 || length != (count + 1) * ((format == 0) ? 2 : 4)) {
			throw new FontDataException("loca", -1, "Invalid WOFF2 loca length or offset format");
		}
	}

	/**
	 * Recover omitted left bearings from the glyphs when WOFF2 changed only the spacing table
	 * and left the original outlines intact.
	 * @param tables source font tables
	 * @param count number of glyphs
	 * @return left edge of each glyph, with zero for empty glyphs
	 */
	private static int[] readLeftBounds(Tables tables, int count) {
		int format = tables.need("head").u16(50);
		Bytes loca = tables.need("loca");
		checkLocations(loca.length(), count, format);
		Bytes glyf = tables.entry("glyf");
		int[] left = new int[count];
		for (int i = 0; i < count; i++) {
			Bytes glyph = Glyf.data(glyf, loca, format == 1, i);
			left[i] = (glyph != null) ? glyph.i16(2) : 0;
		}
		return left;
	}

	/**
	 * Reconstruct omitted horizontal bearings from the glyph bounds.
	 * @param tables the font directory with restored outlines
	 * @param glyphs cached bounds from the outline transform, if applied
	 * @param maxBytes space left for the restored table
	 * @return the reconstructed hmtx table
	 */
	static byte[] hmtx(Tables tables, @Nullable GlyphTables glyphs, int maxBytes) {
		int n = (glyphs != null) ? glyphs.left.length : tables.need("maxp").u16(4);
		int full = tables.need("hhea").u16(34);
		Bytes table = tables.need("hmtx");
		int flags = table.u8(0);
		if (flags < 1 || flags > 3 || full < 1 || full > n) {
			throw new FontDataException("hmtx", -1, "WOFF2 font has a broken table 'hmtx'");
		}
		int size = 2 * (n + full);
		if (size > maxBytes) {
			throw new FontLimits.Exceeded("Restored hmtx exceeds decoded font limit");
		}
		Stream bearings = new Stream(table).skip(1 + 2 * full);
		int[] left = (glyphs != null) ? glyphs.left : readLeftBounds(tables, n);
		Output out = new Output(size);
		for (int i = 0; i < n; i++) {
			if (i < full) {
				out.u16(table.u16(1 + 2 * i));
			}
			int mask = (i < full) ? 1 : 2;
			out.u16(((flags & mask) == 0) ? bearings.i16() : left[i]);
		}
		if (bearings.at(0) != table.length()) {
			throw table.invalid(bearings.at(0), "Unexpected WOFF2 hmtx length");
		}
		return out.toByteArray();
	}

}
