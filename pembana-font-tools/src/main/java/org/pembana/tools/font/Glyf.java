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

import org.jspecify.annotations.Nullable;

/**
 * Read and adjust TrueType shapes. A glyph is the drawing used to display a letter,
 * symbol or part of a character. The {@code loca} table tells us where to find each
 * drawing in {@code glyf}. A drawing can be a set of paths or a combination of
 * other glyphs, such as a letter and an accent.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Glyf {

	/** Bytes occupied by the contour count and bounding box at the start of a glyph. */
	static final int HEADER_SIZE = 10;

	/** Depth limit that stops a glyph from referencing itself indefinitely. */
	private static final int DEEPEST = 16;

	/** Extra points after the outline that mark the horizontal and vertical spacing edges. */
	private static final int LEFT = 4;

	/** Maximum number of simple glyphs kept for reuse when drawing composite glyphs. */
	private static final int CACHE_LIMIT = 512; // Power of two for the cache index.

	/** Upper bound on both points and contours for a glyph to qualify for caching. */
	private static final int MAX_CACHED_POINTS = 256;

	/** Packed descriptions of the shapes that make up the font. */
	private final Bytes outlines;

	/** Offsets marking where each glyph begins and ends in the outline data. */
	private final Bytes loca;

	/** Whether offsets are four-byte positions instead of two-byte counts of byte pairs. */
	private final boolean longOffsets;

	/** Original widths and left margins used to place horizontal spacing points. */
	private final Metrics metrics;

	/** Original vertical spacing, if the font supports vertical text. */
	private final @Nullable Metrics heights;

	/** Changes to point positions for the chosen settings, or null when none apply. */
	private final @Nullable Gvar gvar;

	/** Small outlines reused within this face, for example an accent shared by many letters. */
	private final @Nullable Points[] simpleCache;

	/** Glyph occupying each cache slot, so two glyphs mapped to the same slot stay distinct. */
	private final int[] cachedIds;


	/**
	 * Read outlines and their metrics for a single set of coordinates.
	 * @param glyf the outline table
	 * @param loca the glyph index table
	 * @param longOffsets whether loca contains 32-bit offsets
	 * @param metrics horizontal glyph metrics
	 * @param heights optional vertical metrics
	 * @param gvar optional glyph deltas
	 */
	Glyf(Bytes glyf, Bytes loca, boolean longOffsets, Metrics metrics, @Nullable Metrics heights, @Nullable Gvar gvar) {
		this.outlines = glyf;
		this.loca = loca;
		this.longOffsets = longOffsets;
		this.metrics = metrics;
		this.heights = heights;
		this.gvar = gvar;
		this.simpleCache = new @Nullable Points[Math.min(CACHE_LIMIT, metrics.glyphCount())];
		this.cachedIds = new int[this.simpleCache.length];
	}

	/**
	 * Resolve a glyph and any parts it uses at the chosen settings.
	 * @param id glyph index
	 * @return the resulting outline and spacing points
	 */
	Points instance(int id) {
		return points(id, 0);
	}

	/**
	 * Check that a glyph exists before following its offsets.
	 * @param glyph glyph index
	 * @return the glyph record, or null for a glyph with no stored outline
	 */
	private @Nullable Bytes data(int glyph) {
		if (glyph < 0 || glyph >= this.metrics.glyphCount()) {
			throw new FontDataException("glyf", -1, "font has no glyph " + glyph);
		}
		return data(this.outlines, this.loca, this.longOffsets, glyph);
	}

	/**
	 * Locate one glyph within the outline table.
	 * @param glyf the outline table
	 * @param loca the glyph index table
	 * @param longOffsets whether loca contains 32-bit offsets
	 * @param glyph glyph index
	 * @return the encoded glyph, or null for an empty outline
	 */
	static @Nullable Bytes data(Bytes glyf, Bytes loca, boolean longOffsets, int glyph) {
		int from = longOffsets ? loca.u32(4 * glyph) : 2 * loca.u16(2 * glyph);
		int to = longOffsets ? loca.u32(4 * glyph + 4) : 2 * loca.u16(2 * glyph + 2);
		if (to < from || to > glyf.length()) {
			throw loca.invalid((longOffsets ? 4 : 2) * (glyph + 1), "Bad glyph location");
		}
		return (to == from) ? null : glyf.part(from, to - from);
	}

	/**
	 * Read the shape directly or assemble it from other glyphs. Even an empty shape, such as a
	 * space, needs points for its spacing.
	 * @param glyph glyph index
	 * @param depth number of enclosing composite glyphs
	 * @return positioned points for this face
	 */
	private Points points(int glyph, int depth) {
		if (depth > DEEPEST) {
			throw new FontDataException("glyf", -1, "glyph " + glyph + " contains itself");
		}
		// Composite glyphs can reference the same accent or base many times. Cache only
		// simple glyphs so recursion checks still apply to every compound glyph.
		int slot = glyph & (CACHE_LIMIT - 1);
		Points cached = (slot < this.simpleCache.length) ? this.simpleCache[slot] : null;
		if (cached != null && this.cachedIds[slot] == glyph) {
			return cached;
		}
		Bytes in = data(glyph);
		if (in == null) {
			Points none = new Points(0, 0);
			phantoms(none, glyph, 0, 0);
			if (this.gvar != null) {
				this.gvar.vary(glyph, none);
			}
			return none;
		}
		if (in.i16(0) < 0) {
			return composite(glyph, in, depth);
		}
		Points result = simple(glyph, in);
		if (result.size() <= MAX_CACHED_POINTS && result.ends.length <= MAX_CACHED_POINTS) {
			this.simpleCache[slot] = result;
			this.cachedIds[slot] = glyph;
		}
		return result;
	}

	/**
	 * Add invisible points so a change in shape can also change the spacing.
	 * @param outline points to update
	 * @param glyph glyph index
	 * @param xMin left edge of the original shape
	 * @param yMax top edge of the original shape
	 */
	private void phantoms(Points outline, int glyph, double xMin, double yMax) {
		int n = outline.size();
		outline.x[n] = xMin - this.metrics.leftBearing(glyph);
		outline.x[n + 1] = outline.x[n] + this.metrics.advance(glyph);
		if (this.heights != null) {
			outline.y[n + 2] = yMax + this.heights.leftBearing(glyph);
			outline.y[n + 3] = outline.y[n + 2] - this.heights.advance(glyph);
		}
	}

	/**
	 * Decode the closed paths of a single shape, apply the selected variations and round the
	 * visible points before other glyphs can reuse them.
	 * @param glyph glyph index
	 * @param in original glyph record
	 * @return positioned points with their paths and drawing instructions
	 */
	private Points simple(int glyph, Bytes in) {
		int contours = in.i16(0);
		int n = (contours == 0) ? 0 : in.u16(8 + 2 * contours) + 1;
		Points outline = new Points(n, contours);
		int previous = -1;
		for (int i = 0; i < contours; i++) {
			outline.ends[i] = in.u16(HEADER_SIZE + 2 * i);
			if (outline.ends[i] <= previous || outline.ends[i] >= n) {
				throw in.invalid(HEADER_SIZE + 2 * i, "contours of glyph " + glyph + " are broken");
			}
			previous = outline.ends[i];
		}
		int at = HEADER_SIZE + 2 * contours;
		if (at < in.length()) {
			outline.instructions = in.part(at + 2, in.u16(at));
			at += 2 + in.u16(at);
		}
		int[] flags = new int[n];
		int point = 0;
		while (point < n) {
			int flag = in.u8(at++);
			int repeat = ((flag & 8) == 0) ? 0 : in.u8(at++);
			if (repeat >= n - point) {
				throw in.invalid(at - 1, "Flag repeat exceeds glyph point count");
			}
			for (int r = 0; r <= repeat; r++) {
				outline.on[point] = (flag & 1) != 0;
				flags[point++] = flag;
			}
		}
		at = coordinates(in, at, flags, 2, 16, outline.x);
		coordinates(in, at, flags, 4, 32, outline.y);
		phantoms(outline, glyph, in.i16(2), in.i16(8));
		if (this.gvar != null) {
			this.gvar.vary(glyph, outline);
		}
		// These are the actual integer coordinates referenced by component transforms.
		for (int i = 0; i < n; i++) {
			outline.x[i] = VariationUtils.round(outline.x[i]);
			outline.y[i] = VariationUtils.round(outline.y[i]);
		}
		return outline;
	}

	/**
	 * Recover the positions along one axis by adding each step to the previous position.
	 * @param in glyph record
	 * @param at start of the encoded steps
	 * @param flags storage flags for each point
	 * @param small bit that marks a one-byte step
	 * @param same bit that marks a positive short step or an unchanged position
	 * @param target array to receive absolute positions
	 * @return offset of the next unread byte
	 */
	private static int coordinates(Bytes in, int at, int[] flags, int small, int same, double[] target) {
		int value = 0;
		for (int i = 0; i < flags.length; i++) {
			if ((flags[i] & small) != 0) {
				int delta = in.u8(at++);
				value += ((flags[i] & same) == 0) ? -delta : delta;
			}
			else if ((flags[i] & same) == 0) {
				value += in.i16(at);
				at += 2;
			}
			target[i] = value;
		}
		return at;
	}

	/**
	 * Count the pieces of a composite glyph before allocating space for them.
	 * @param in composite glyph record
	 * @return number of directly referenced pieces
	 */
	private static int componentCount(Bytes in) {
		int n = 0;
		int at = HEADER_SIZE;
		int flags;
		do {
			flags = in.u16(at);
			at += size(flags);
			n++;
		}
		while ((flags & 0x20) != 0);
		return n;
	}

	/**
	 * Assemble a shape such as an accented letter from separately drawn parts. Keep the
	 * original references so the exporter can still write a composite glyph.
	 * @param glyph index of the assembled glyph
	 * @param in composite glyph record
	 * @param depth current nesting depth
	 * @return combined points and the adjusted placement of each part
	 */
	private Points composite(int glyph, Bytes in, int depth) {
		int n = componentCount(in);
		Points offsets = new Points(n, 0);
		int[] starts = new int[n];
		int at = HEADER_SIZE;
		for (int i = 0; i < n; i++) {
			starts[i] = at;
			int flags = in.u16(at);
			if ((flags & 2) != 0) {
				boolean wide = hasWordArguments(flags);
				offsets.x[i] = wide ? in.i16(at + 4) : in.i8(at + 4);
				offsets.y[i] = wide ? in.i16(at + 6) : in.i8(at + 5);
			}
			at += size(flags);
		}
		phantoms(offsets, glyph, in.i16(2), in.i16(8));
		if (this.gvar != null) {
			this.gvar.vary(glyph, offsets);
		}
		// Keep each composite's own gvar phantom points for its stored metrics.
		// USE_MY_METRICS is preserved on the component for the rasterizer.
		Points[] parts = new Points[n];
		int count = 0;
		for (int i = 0; i < n; i++) {
			parts[i] = points(in.u16(starts[i] + 2), depth + 1);
			count = Math.addExact(count, parts[i].size());
		}
		// Only coordinates are needed to find bounds and place point-matched components.
		Points all = new Points(count, 0);
		int pos = 0;
		for (int i = 0; i < n; i++) {
			place(parts[i], in, starts[i], offsets.x[i], offsets.y[i], all, pos);
			pos += parts[i].size();
		}
		for (int i = 0; i < LEFT; i++) {
			all.x[all.size() + i] = offsets.x[n + i];
			all.y[all.size() + i] = offsets.y[n + i];
		}
		all.composite = new Components(in, offsets);
		if ((in.u16(starts[n - 1]) & 0x100) != 0) {
			all.instructions = in.part(at + 2, in.u16(at));
		}
		return all;
	}

	/**
	 * Compute the encoded length of a component record.
	 * @param flags the component flags
	 * @return the size in bytes
	 */
	static int size(int flags) {
		int size = matrixOffset(flags);
		if ((flags & 8) != 0) {
			return size + 2;
		}
		if ((flags & 0x40) != 0) {
			return size + 4;
		}
		return ((flags & 0x80) == 0) ? size : size + 8;
	}

	/**
	 * Locate the optional scale or transformation after the two placement arguments.
	 * @param flags component flags
	 * @return byte offset from the start of the component record
	 */
	static int matrixOffset(int flags) {
		return hasWordArguments(flags) ? 8 : 6;
	}

	/**
	 * Check how much space the two placement arguments occupy.
	 * @param flags component flags
	 * @return whether each argument uses two bytes
	 */
	private static boolean hasWordArguments(int flags) {
		return (flags & 1) != 0;
	}

	/**
	 * Transform a component and position it either by a distance or by joining one of its
	 * points to a point already drawn.
	 * @param part points of the component
	 * @param in composite glyph record
	 * @param at start of this component's description
	 * @param dx horizontal shift for distance-based placement
	 * @param dy vertical shift for distance-based placement
	 * @param destination combined outline to extend
	 * @param pos first free point in the combined outline
	 */
	private static void place(Points part, Bytes in, int at, double dx, double dy, Points destination, int pos) {
		int flags = in.u16(at);
		int m = at + matrixOffset(flags);
		double a = 1;
		double b = 0;
		double c = 0;
		double d = 1;
		if ((flags & 8) != 0) {

			a = in.f2dot14(m);
			d = a;
		}
		else if ((flags & 0x40) != 0) {

			a = in.f2dot14(m);
			d = in.f2dot14(m + 2);
		}
		else if ((flags & 0x80) != 0) {

			a = in.f2dot14(m);
			b = in.f2dot14(m + 2);
			c = in.f2dot14(m + 4);
			d = in.f2dot14(m + 6);
		}
		for (int i = 0; i < part.size(); i++) {

			double x = part.x[i];
			destination.x[pos + i] = a * x + c * part.y[i];
			destination.y[pos + i] = b * x + d * part.y[i];
		}
		if ((flags & 2) == 0) {

			boolean wide = hasWordArguments(flags);
			int to = wide ? in.u16(at + 4) : in.u8(at + 4);
			int own = wide ? in.u16(at + 6) : in.u8(at + 5);
			if (to >= pos || own >= part.size()) {

				throw new FontDataException("glyf", -1, "a glyph is joined at a point that is not there");
			}
			dx = destination.x[to] - destination.x[pos + own];
			dy = destination.y[to] - destination.y[pos + own];
		}
		else {
			boolean scaled = (flags & 0x1800) == 0x800;
			dx = componentOffset(dx, scaled, a, b);
			dy = componentOffset(dy, scaled, c, d);
		}
		for (int i = 0; i < part.size(); i++) {

			destination.x[pos + i] += dx;
			destination.y[pos + i] += dy;
		}
	}

	/**
	 * Round the shift to the same whole units written to the font. If the component
	 * also scales its offsets, multiply by the length of the transformed axis.
	 * @param offset shift along one axis before rounding
	 * @param scaled whether the component's scale applies to this shift
	 * @param x horizontal part of the transformed unit vector
	 * @param y vertical part of the transformed unit vector
	 * @return the shift to use when placing the component
	 */
	private static double componentOffset(double offset, boolean scaled, double x, double y) {
		double shift = StaticFont.signed(offset);
		return scaled ? shift * Math.sqrt(x * x + y * y) : shift;
	}


	/**
	 * Outline points followed by four phantom points for the horizontal and vertical
	 * origins and advances.
	 */
	static final class Points {

		/** Horizontal coordinates followed by four slots for spacing points. */
		final double[] x;

		/** Vertical coordinates followed by four slots for spacing points. */
		final double[] y;

		/**
		 * For each outline point, whether it lies on the path or controls the bend of a curve.
		 */
		final boolean[] on;

		/** The last point of each contour. */
		final int[] ends;

		/** Optional instructions for adjusting the drawing to a screen's pixel grid. */
		@Nullable Bytes instructions;

		/** Original component references and adjusted positions, absent for simple glyphs. */
		@Nullable Components composite;

		/**
		 * Reserve space for the drawing and its four invisible spacing points.
		 * @param n number of drawing points or component positions
		 * @param contours number of closed paths with recorded endpoints
		 */
		Points(int n, int contours) {
			this.x = new double[n + LEFT];
			this.y = new double[n + LEFT];
			this.on = new boolean[n];
			this.ends = new int[contours];
		}

		/**
		 * Count the stored positions without the four extra spacing points.
		 * @return number of drawing points or component positions
		 */
		int size() {
			return this.on.length;
		}

	}


	/**
	 * Retain the original component records and instance displacements.
	 * @param original the encoded composite glyph
	 * @param offsets instance displacements
	 */
	record Components(Bytes original, Points offsets) {
	}

}
