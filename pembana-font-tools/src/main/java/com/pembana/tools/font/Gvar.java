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
 * Work out how far to move the points of a TrueType glyph when settings such as
 * weight change. The font stores groups of changes called tuples. Each tuple describes
 * where its changes apply and where they have the most effect. The same approach
 * adjusts the control values used to align strokes to pixels.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Gvar {

	/** Source data describing how each glyph moves as axis settings change. */
	private final Bytes table;

	/** Glyph offsets are relative to this array, after the header and offset list. */
	private final Bytes data;

	/** Whether glyph offsets are stored as byte positions instead of counts of byte pairs. */
	private final boolean wide;

	/** Selected position on each axis relative to its default. */
	private final double[] at;


	/**
	 * Prepare to apply one set of axis settings to many glyphs.
	 * @param table glyph variation data from {@code gvar}
	 * @param at normalized axis coordinates
	 * @param glyphCount number of glyphs declared in {@code maxp}
	 */
	Gvar(Bytes table, double[] at, int glyphCount) {
		if (table.u16(0) != 1) {
			throw table.invalid(0, "Unsupported gvar version");
		}
		if (table.u16(4) != at.length) {
			throw table.invalid(4, "Axis count does not match fvar");
		}
		if (table.u16(12) != glyphCount) {
			throw table.invalid(12, "Glyph count does not match maxp");
		}
		this.wide = (table.u16(14) & 1) != 0;
		int directoryEnd = 20 + (glyphCount + 1) * (this.wide ? 4 : 2);
		int start = table.u32(16);
		if (start < directoryEnd || start > table.length()) {
			throw table.invalid(16, "Invalid glyph variation data offset");
		}
		int shared = table.u16(6);
		if (shared != 0) {
			int offset = table.u32(8);
			if (offset < directoryEnd || 2L * at.length * shared > table.length() - offset) {
				throw table.invalid(8, "Invalid shared tuple array");
			}
		}
		this.data = table.from(start);
		this.table = table;
		this.at = at;
	}

	/**
	 * Combine all applicable movements before changing the outline so every adjustment starts
	 * from the same original points.
	 * @param glyph glyph index
	 * @param outline drawing and spacing points to move in place
	 */
	void vary(int glyph, Glyf.Points outline) {
		int size = this.wide ? 4 : 2;
		int offset = 20 + size * glyph;
		int from = this.wide ? this.table.u32(offset) : 2 * this.table.u16(offset);
		int to = this.wide ? this.table.u32(offset + size) : 2 * this.table.u16(offset + size);
		if (from > this.data.length()) {
			throw this.table.invalid(offset, "Invalid glyph variation start");
		}
		if (to < from || to > this.data.length()) {
			throw this.table.invalid(offset + size, "Invalid glyph variation end");
		}
		if (to == from) {
			return;
		}
		Bytes in = this.data.part(from, to - from);
		int n = outline.x.length;
		double[] sumX = new double[n];
		double[] sumY = new double[n];
		tuples(this.table, in, this.at, n, (points, dx, dy, share) -> {
			if (dy == null) {
				throw in.invalid(0, "Missing vertical deltas");
			}
			add(outline, points, dx, dy, share, sumX, sumY);
		});
		for (int i = 0; i < n; i++) {
			outline.x[i] += sumX[i];
			outline.y[i] += sumY[i];
		}
	}

	/**
	 * Add up changes to each pixel alignment value. An omitted entry stays unchanged.
	 * @param cvar the control value variation table
	 * @param at normalized coordinates
	 * @param n number of control values
	 * @return one accumulated delta per control value
	 */
	static double[] controlDeltas(Bytes cvar, double[] at, int n) {
		if (cvar.i32(0) != 0x10000) {
			throw cvar.invalid(0, "Unsupported cvar version");
		}
		double[] sum = new double[n];
		tuples(null, cvar, at, n, (points, dx, dy, share) -> {
			for (int i = 0; i < dx.length; i++) {
				int index = (points != null) ? points[i] : i;
				sum[index] += share * dx[i];
			}
		});
		return sum;
	}


	/**
	 * Read the active variation tuples for one glyph or control value table.
	 * @param table the glyph variation table, or null for control values
	 * @param in the tuple data
	 * @param at normalized coordinates
	 * @param n number of addressable points or control values
	 * @param tuple consumer of each active tuple
	 */
	private static void tuples(@Nullable Bytes table, Bytes in, double[] at, int n, Tuple tuple) {
		boolean cvar = table == null;
		int axes = (table != null) ? table.u16(4) : at.length;
		int base = cvar ? 4 : 0;
		int flags = in.u16(base);
		int offset = in.u16(base + 2);
		Packed data = new Packed(in, offset);
		int[] shared = ((flags & 0x8000) == 0) ? null : data.points(n);
		int tuples = flags & 0xFFF;
		int start = data.at;
		int header = base + 4;
		for (int t = 0; t < tuples; t++) {
			TupleHeader current = readHeader(table, in, at, axes, header);
			header = current.end();
			if (header > offset) {
				throw in.invalid(offset, "Overlapping tuple header and data");
			}
			current.apply(in.part(start, current.size()), shared, n, cvar, tuple);
			start += current.size();
		}
	}

	/**
	 * Read where a set of movements applies and calculate its influence at the chosen
	 * coordinates. The position of maximum influence can be shared by several sets.
	 * @param table source of shared positions, or null for control values
	 * @param in local variation data
	 * @param at normalized coordinates
	 * @param axes number of axes described by each position
	 * @param header start of the header in bytes
	 * @return the data length, next header position, point selection flag and weight
	 */
	private static TupleHeader readHeader(@Nullable Bytes table, Bytes in, double[] at, int axes, int header) {
		int size = in.u16(header);
		int index = in.u16(header + 2);
		header += 4;
		Bytes peak;
		int peakAt;
		if ((index & 0x8000) != 0) {
			peak = in;
			peakAt = header;
			header += 2 * axes;
		}
		else {
			if (table == null) {
				throw in.invalid(header - 2, "Missing cvar peak");
			}
			if ((index & 0xFFF) >= table.u16(6)) {
				throw in.invalid(header - 2, "Invalid shared tuple index");
			}
			peak = table;
			peakAt = table.u32(8) + 2 * axes * (index & 0xFFF);
		}
		boolean between = (index & 0x4000) != 0;
		double weight = 1;
		for (int a = 0; a < axes && weight != 0; a++) {
			double v = peak.f2dot14(peakAt + 2 * a);
			double low = between ? in.f2dot14(header + 2 * a) : Math.min(v, 0);
			double high = between ? in.f2dot14(header + 2 * axes + 2 * a) : Math.max(v, 0);
			weight *= share(at[a], low, v, high, between);
		}
		if (between) {
			header += 4 * axes;
		}
		return new TupleHeader(size, header, (index & 0x2000) != 0, weight);
	}

	/**
	 * Find the fraction of this group's movement to apply along one axis.
	 * @param v normalized coordinate
	 * @param low lower boundary
	 * @param peak point of maximum influence
	 * @param high upper boundary
	 * @param between whether the tuple specifies an intermediate region
	 * @return the weight for this coordinate
	 */
	private static double share(double v, double low, double peak, double high, boolean between) {
		if (between || peak == 0 || v == peak) {
			return VariationUtils.share(v, low, peak, high);
		}
		return (v == 0 || v < low || v > high) ? 0 : v / peak;
	}

	/**
	 * Add this group's movements, estimating any missing shifts along each path.
	 * @param outline original glyph points
	 * @param points indices with explicit deltas, or null for all points
	 * @param dx horizontal adjustments
	 * @param dy vertical adjustments
	 * @param share tuple weight
	 * @param sumX accumulated horizontal displacements
	 * @param sumY accumulated vertical displacements
	 */
	private static void add(Glyf.Points outline, int @Nullable [] points, double[] dx, double[] dy, double share,
			double[] sumX, double[] sumY) {

		int n = outline.x.length;
		if (points == null) {

			for (int i = 0; i < n; i++) {

				sumX[i] += share * dx[i];
				sumY[i] += share * dy[i];
			}
			return;
		}
		double[] allX = new double[n];
		double[] allY = new double[n];
		boolean[] given = new boolean[n];
		for (int i = 0; i < points.length; i++) {
			given[points[i]] = true;
			allX[points[i]] += dx[i];
			allY[points[i]] += dy[i];
		}
		int first = 0;
		for (int end : outline.ends) {

			fill(outline.x, allX, given, first, end);
			fill(outline.y, allY, given, first, end);
			first = end + 1;
		}
		for (int i = 0; i < n; i++) {

			sumX[i] += share * allX[i];
			sumY[i] += share * allY[i];
		}
	}

	/**
	 * Estimate missing movements from neighboring points on the same closed path.
	 * @param v original coordinates
	 * @param d displacements to complete
	 * @param given points with explicit changes
	 * @param first index of the first point
	 * @param last index of the last point
	 */
	private static void fill(double[] v, double[] d, boolean[] given, int first, int last) {
		int start = first;
		while (start <= last && !given[start]) {
			start++;
		}
		if (start > last) {
			return;
		}
		int size = last - first + 1;
		int before = start;
		for (int step = 1; step <= size; step++) {
			int i = first + (start - first + step) % size;
			if (!given[i]) {
				continue;
			}
			int low = (v[before] <= v[i]) ? before : i;
			int high = (low == before) ? i : before;
			for (int k = first + (before - first + 1) % size; k != i; k = first + (k - first + 1) % size) {
				d[k] = between(v[k], v[low], v[high], d[low], d[high]);
			}
			before = i;
		}
	}

	/**
	 * Estimate a point's movement from its neighbors. Outside their range use the nearer
	 * endpoint. If the endpoints coincide but disagree, leave the point in place.
	 * @param v original coordinate
	 * @param low lower neighboring coordinate
	 * @param high higher neighboring coordinate
	 * @param lowDelta movement at the lower coordinate
	 * @param highDelta movement at the higher coordinate
	 * @return movement to apply along this axis
	 */
	private static double between(double v, double low, double high, double lowDelta, double highDelta) {
		if (low == high) {
			return (lowDelta == highDelta) ? lowDelta : 0;
		}
		if (v <= low) {
			return lowDelta;
		}
		if (v >= high) {
			return highDelta;
		}
		return lowDelta + (highDelta - lowDelta) * (v - low) / (high - low);
	}


	/**
	 * Consume the weighted adjustment for a tuple.
	 */
	@FunctionalInterface
	private interface Tuple {

		/**
		 * Receive one set of changes and the fraction that applies to the selected face.
		 * @param points affected indices, or null for all entries
		 * @param dx horizontal movements or control value changes
		 * @param dy vertical movements, or null for control values
		 * @param share fraction of each change to apply
		 */
		void apply(int @Nullable [] points, double[] dx, double @Nullable [] dy, double share);

	}


	/**
	 * Locate and weight the deltas of one tuple.
	 * @param size length of the packed data in bytes
	 * @param end offset immediately following this header
	 * @param privatePoints whether the tuple provides its own point selection
	 * @param weight contribution of this tuple at the current coordinates
	 */
	private record TupleHeader(int size, int end, boolean privatePoints, double weight) {

		/**
		 * Unpack the changes only when they affect this face, giving a local list of points
		 * priority over the shared list.
		 * @param packed encoded changes for this set
		 * @param shared shared indices, or null for all entries
		 * @param n entry count when no list is given
		 * @param cvar whether the data adjusts control values instead of point pairs
		 * @param tuple recipient of the decoded changes
		 */
		void apply(Bytes packed, int @Nullable [] shared, int n, boolean cvar, Tuple tuple) {
			if (this.weight == 0) {
				return;
			}
			Packed data = new Packed(packed, 0);
			int[] points = this.privatePoints ? data.points(n) : shared;
			int count = (points != null) ? points.length : n;
			double[] dx = data.deltas(count);
			tuple.apply(points, dx, cvar ? null : data.deltas(count), this.weight);
		}

	}


	/**
	 * Decode runs of packed numbers.
	 */
	private static final class Packed {

		/** Encoded point indices and movements for the reader to unpack. */
		private final Bytes in;

		/** Offset of the next unread byte in the packed data. */
		private int at;

		/**
		 * Begin reading a sequence of packed values.
		 * @param in data containing the sequence
		 * @param at starting byte offset
		 */
		Packed(Bytes in, int at) {
			this.in = in;
			this.at = at;
		}

		/**
		 * Recover point numbers by adding the gaps between successive indices.
		 * @param limit number of addressable glyph points or control values
		 * @return the selected point indices, or null for every point
		 */
		int @Nullable [] points(int limit) {
			int n = this.in.u8(this.at++);
			if (n == 0) {
				return null;
			}
			if ((n & 0x80) != 0) {
				n = (n & 0x7F) << 8 | this.in.u8(this.at++);
			}
			int[] points = new int[n];
			int value = 0;
			int i = 0;
			while (i < n) {
				int control = this.in.u8(this.at++);
				int run = (control & 0x7F) + 1;
				if (run > n - i) {
					throw this.in.invalid(this.at - 1, "Point run exceeds declared count");
				}
				boolean words = (control & 0x80) != 0;
				for (int j = 0; j < run; j++) {
					value = nextPoint(value, words, limit);
					points[i++] = value;
				}
			}
			return points;
		}

		/**
		 * Decode one gap and check the resulting index before advancing past the gap.
		 * @param previous preceding point index, or zero for the first point
		 * @param words whether each gap occupies two bytes instead of one
		 * @param limit number of addressable glyph points or control values
		 * @return the next point index
		 */
		private int nextPoint(int previous, boolean words, int limit) {
			int gap = words ? this.in.u16(this.at) : this.in.u8(this.at);
			int value = previous + gap;
			if (value >= limit) {
				throw this.in.invalid(this.at, "Variation point index out of range");
			}
			this.at += words ? 2 : 1;
			return value;
		}

		/**
		 * Unpack changes in groups. A single header can represent a whole run of zeros.
		 * @param n number of changes expected
		 * @return signed changes in their original order
		 */
		double[] deltas(int n) {
			double[] deltas = new double[n];
			int i = 0;
			while (i < n) {
				int control = this.in.u8(this.at++);
				int size = switch (control >> 6) {
					case 0 -> 1;
					case 1 -> 2;
					case 2 -> 0;
					default -> 4;
				};
				int run = (control & 0x3F) + 1;
				if (run > n - i) {
					throw this.in.invalid(this.at - 1, "Delta run exceeds expected count");
				}
				for (int j = 0; j < run; j++) {
					deltas[i++] = switch (size) {
						case 0 -> 0;
						case 1 -> this.in.i8(this.at);
						case 2 -> this.in.i16(this.at);
						default -> this.in.i32(this.at);
					};
					this.at += size;
				}
			}
			return deltas;
		}

	}

}
