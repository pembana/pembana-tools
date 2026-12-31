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

package org.pembana.tools.font;

import java.nio.ByteBuffer;
import java.util.IntSummaryStatistics;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * Measure the finished glyphs and write their spacing in glyph order. A change in
 * weight can move both a shape and its starting point. Measure each margin from
 * the new starting point before saving it in {@code hmtx} or {@code vmtx}.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class StaticMetrics {

	/** Selected face whose drawings and spacing will be measured together. */
	private final VariableFace face;

	/** Spacing records for text that runs across the page. */
	private final MetricLine horizontal;

	/** Spacing records for vertical text, if supported by the font. */
	private final @Nullable MetricLine vertical;

	/** Original vertical starting positions in the optional {@code VORG} table. */
	private final @Nullable Bytes vorg;

	/** Adjusted vertical starting position of each glyph when the source supplies origins. */
	private final int @Nullable [] origins;

	/** Positive widths used to calculate the font's average horizontal advance. */
	private final IntSummaryStatistics advances = new IntSummaryStatistics();

	/** Whether every left bearing so far equals the left edge of its glyph's bounds. */
	private boolean leftEdgesMatch = true;

	/** Leftmost edge of any nonempty glyph seen so far. */
	private int l = 32767;

	/** Lowest edge of any nonempty glyph seen so far. */
	private int b = 32767;

	/** Rightmost edge of any nonempty glyph seen so far. */
	private int r = -32768;

	/** Highest edge of any nonempty glyph seen so far. */
	private int t = -32768;


	/**
	 * Prepare to collect spacing and bounds in glyph order, reserving vertical records only
	 * when the source supplies them.
	 * @param face font at the selected axis settings
	 */
	StaticMetrics(VariableFace face) {
		this.face = face;
		this.horizontal = new MetricLine(face.glyphCount());
		this.vertical = (face.vertical != null) ? new MetricLine(face.glyphCount()) : null;
		this.vorg = face.tables.get("VORG");
		this.origins = (this.vorg != null) ? new int[face.glyphCount()] : null;
	}

	/**
	 * Search the sorted list of exceptions to the font's default vertical origin.
	 * @param table original vertical origin table
	 * @param id glyph index
	 * @return the glyph's starting height or the default if it has no entry
	 */
	private static int origin(Bytes table, int id) {
		int i = 0;
		int end = table.u16(6);
		while (i < end) {
			int k = (i + end) >>> 1;
			int g = table.u16(8 + 4 * k);
			if (g == id) {
				return table.i16(10 + 4 * k);
			}
			if (g < id) {
				i = k + 1;
			}
			else {
				end = k;
			}
		}
		return table.i16(4);
	}

	/**
	 * Record the space a glyph occupies and extend the font's overall bounds. An empty glyph
	 * such as a space can still advance the pen.
	 * @param id glyph index in output order
	 * @param advance horizontal distance to the next glyph
	 * @param bounds rectangle enclosing the drawing
	 * @param points positioned TrueType points, or null for CFF outlines
	 */
	void glyph(int id, int advance, Bounds bounds, Glyf.@Nullable Points points) {
		Glyf.Points phantoms = this.face.tables.has("gvar") ? points : null;
		int lsb;
		if (phantoms != null) {
			lsb = VariationUtils.round(bounds.left() - phantoms.x[phantoms.size()]);
		}
		else if (points == null && !bounds.empty()) {
			lsb = bounds.left();
		}
		else {
			lsb = this.face.metrics.leftBearing(id) + this.face.delta(id, false, 12);
		}
		this.horizontal.add(advance, lsb, bounds.right() - bounds.left(), bounds.empty());
		if (advance > 0) {
			this.advances.accept(advance);
		}
		if (!bounds.empty()) {
			this.l = Math.min(this.l, bounds.left());
			this.r = Math.max(this.r, bounds.right());
			this.b = Math.min(this.b, bounds.bottom());
			this.t = Math.max(this.t, bounds.top());
		}
		this.leftEdgesMatch &= lsb == bounds.left();
		verticalMetrics(id, bounds, phantoms);
	}

	/**
	 * Calculate where a glyph starts in vertical text and how far to move to the next one. Use
	 * the invisible spacing points when explicit adjustments are unavailable.
	 * @param id glyph index
	 * @param bounds rectangle enclosing the drawing
	 * @param phantoms outline with adjusted spacing points, or null when unavailable
	 */
	private void verticalMetrics(int id, Bounds bounds, Glyf.@Nullable Points phantoms) {
		if (this.origins != null && this.vorg != null) {
			this.origins[id] = origin(this.vorg, id) + this.face.delta(id, true, 20);
		}
		if (this.vertical == null || this.face.vertical == null) {
			return;
		}
		int height = this.face.vertical.advance(id) + this.face.delta(id, true, 8);
		int tsb = this.face.vertical.leftBearing(id) + this.face.delta(id, true, 12);
		if (phantoms != null) {
			int n = phantoms.size();
			double y = phantoms.y[n + 2];
			// An explicit VVAR advance takes precedence for a vertical variable font.
			Bytes vvar = this.face.tables.has("VVAR") ? this.face.tables.need("VVAR") : null;
			if (vvar == null) {
				height = VariationUtils.round(y - phantoms.y[n + 3]);
			}
			if (vvar == null || vvar.u32(12) == 0) {
				tsb = VariationUtils.round(y - bounds.top());
			}
		}
		else if (this.origins != null) {
			tsb = this.origins[id] - bounds.top();
		}
		this.vertical.add(Math.max(0, height), tsb, bounds.top() - bounds.bottom(), bounds.empty());
	}

	/**
	 * Write the collected measurements, then adjust font-wide values such as line spacing,
	 * underline thickness and capital height for the selected face.
	 * @param tables output tables to update after all glyphs have been measured
	 */
	void finish(Map<String, byte[]> tables) {
		boolean cff = tables.containsKey("CFF ");
		ByteBuffer head = ByteBuffer.wrap(tables.get("head"));
		head.putInt(8, 0).putShort(50, (short) (cff ? 0 : 1));
		int flags = head.getShort(16) & ~2;
		if (cff) {
			flags &= ~28;
		}
		else if (this.leftEdgesMatch) {
			flags |= 2;
		}
		head.putShort(16, (short) flags);
		if (this.l > this.r) {
			this.l = 0;
			this.b = 0;
			this.r = 0;
			this.t = 0;
		}
		head.position(36)
			.putShort(StaticFont.signed(this.l))
			.putShort(StaticFont.signed(this.b))
			.putShort(StaticFont.signed(this.r))
			.putShort(StaticFont.signed(this.t));
		this.horizontal.write(tables, "hhea", "hmtx");
		if (this.vertical != null) {
			this.vertical.write(tables, "vhea", "vmtx");
		}
		writeOrigins(tables);
		ByteBuffer os = ByteBuffer.wrap(tables.get("OS/2"));
		os.putShort(2, StaticFont.signed(this.advances.getAverage()));
		// Keep formerly synchronized hhea and typographic metrics in sync.
		ByteBuffer hh = ByteBuffer.wrap(tables.get("hhea"));
		if (os.capacity() >= 74 && os.getShort(68) == hh.getShort(4) && os.getShort(70) == hh.getShort(6) &&
				os.getShort(72) == hh.getShort(8)) {
			vary(hh, 4, "hasc", "hdsc", "hlgp");
		}
		vary(os, 10, "sbxs", "sbys", "sbxo", "sbyo", "spxs", "spys", "spxo", "spyo", "strs", "stro");
		vary(os, 68, "hasc", "hdsc", "hlgp", "hcla", "hcld");
		vary(os, 86, "xhgt", "cpht");
		vary(hh, 18, "hcrs", "hcrn", "hcof");
		if (this.vertical != null) {
			ByteBuffer vh = ByteBuffer.wrap(tables.get("vhea"));
			vary(vh, 4, "vasc", "vdsc", "vlgp");
			vary(vh, 18, "vcrs", "vcrn", "vcof");
		}
		vary(ByteBuffer.wrap(tables.get("post")), 8, "undo", "unds");
		if (tables.containsKey("gasp")) {
			ByteBuffer buffer = ByteBuffer.wrap(tables.get("gasp"));
			int n = Short.toUnsignedInt(buffer.getShort(2));
			for (int i = 0; i < Math.min(n - 1, 10); i++) {
				vary(buffer, 4 + 4 * i, "gsp" + i);
			}
		}
	}

	/**
	 * Store the shared vertical origin once and list only glyphs that start at another height.
	 * @param tables destination for the optional {@code VORG} table
	 */
	private void writeOrigins(Map<String, byte[]> tables) {
		if (this.origins == null || this.vorg == null) {
			return;
		}
		int def = this.vorg.i16(4);
		ByteBuffer buffer = ByteBuffer.allocate(8 + 4 * this.origins.length);
		buffer.putInt(0x10000).putShort(StaticFont.signed(def)).putShort((short) 0);
		for (int id = 0; id < this.origins.length; id++) {
			if (this.origins[id] != def) {
				buffer.putShort(StaticFont.unsigned(id)).putShort(StaticFont.signed(this.origins[id]));
			}
		}
		buffer.putShort(6, StaticFont.unsigned((buffer.position() - 8) / 4));
		tables.put("VORG", java.util.Arrays.copyOf(buffer.array(), buffer.position()));
	}

	/**
	 * Apply the face's adjustments to consecutive two-byte measurements, stopping if an older
	 * table ends before the last field.
	 * @param table table to update
	 * @param offset position of the first measurement in bytes
	 * @param tags measurement names in field order
	 */
	private void vary(ByteBuffer table, int offset, String... tags) {
		for (String tag : tags) {
			if (offset + 2 > table.capacity()) {
				return;
			}
			long delta = this.face.change(tag);
			if (delta != 0) {
				boolean nonnegative = tag.startsWith("gsp") || tag.startsWith("hcl");
				short before = table.getShort(offset);
				table.putShort(offset, nonnegative ? StaticFont.unsigned(Short.toUnsignedInt(before) + delta) :
						StaticFont.signed(before + delta));
			}
			offset += 2;
		}
	}


	/**
	 * Record the bounding box for an exported glyph.
	 * @param left minimum x coordinate
	 * @param bottom minimum y coordinate
	 * @param right maximum x coordinate
	 * @param top maximum y coordinate
	 * @param empty whether the glyph has no outline
	 */
	record Bounds(int left, int bottom, int right, int top, boolean empty) {
	}


	/**
	 * Collect the advances and bearings for a single direction.
	 */
	private static final class MetricLine {

		/** One advance and one starting margin for each glyph, in font order. */
		final ByteBuffer data;

		/** Greatest distance to the next glyph along this writing direction. */
		int maxAdvance;

		/** Smallest gap from a glyph's origin to the near edge of its drawing. */
		int minStart = 32767;

		/** Smallest gap from the far edge of a drawing to the next glyph's origin. */
		int minEnd = 32767;

		/** Farthest edge of any drawing measured from its own origin. */
		int extent = -32768;

		/**
		 * Reserve one full spacing record for each glyph.
		 * @param n number of glyphs
		 */
		MetricLine(int n) {
			this.data = ByteBuffer.allocate(4 * n);
		}

		/**
		 * Record a glyph's spacing. Empty shapes contribute to the maximum advance but have no
		 * edges to measure.
		 * @param advance distance to the next origin
		 * @param bearing distance from the origin to the near edge
		 * @param size width or height of the drawing
		 * @param empty whether the glyph has no drawing
		 */
		void add(int advance, int bearing, int size, boolean empty) {
			this.data.putShort(StaticFont.unsigned(advance)).putShort(StaticFont.signed(bearing));
			this.maxAdvance = Math.max(this.maxAdvance, advance);
			if (!empty) {
				this.minStart = Math.min(this.minStart, bearing);
				this.minEnd = Math.min(this.minEnd, advance - bearing - size);
				this.extent = Math.max(this.extent, bearing + size);
			}
		}

		/**
		 * Write the per-glyph records and summarize their extremes in the matching header.
		 * @param tables output tables to update
		 * @param header name of the horizontal or vertical header
		 * @param metrics name of the corresponding spacing table
		 */
		void write(Map<String, byte[]> tables, String header, String metrics) {
			ByteBuffer buffer = ByteBuffer.wrap(tables.get(header));
			if (this.extent == -32768) {
				this.minStart = 0;
				this.minEnd = 0;
				this.extent = 0;
			}
			buffer.position(10)
				.putShort(StaticFont.unsigned(this.maxAdvance))
				.putShort(StaticFont.signed(this.minStart))
				.putShort(StaticFont.signed(this.minEnd))
				.putShort(StaticFont.signed(this.extent));
			buffer.putShort(34, StaticFont.unsigned(this.data.capacity() / 4));
			tables.put(metrics, this.data.array());
		}

	}

}
