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

package com.pembana.tools.font;

import java.nio.ByteBuffer;
import java.util.IntSummaryStatistics;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * Write metrics in glyph order. Keep hmtx/vmtx bearings relative to the varied origin.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class StaticMetrics {

	private final VariableFace face;

	private final MetricLine horizontal;

	private final @Nullable MetricLine vertical;

	private final @Nullable Bytes vorg;

	private final int @Nullable [] origins;

	private final IntSummaryStatistics advances = new IntSummaryStatistics();

	private boolean leftEdgesMatch = true;

	private int l = 32767;

	private int b = 32767;

	private int r = -32768;

	private int t = -32768;


	StaticMetrics(VariableFace face) {
		this.face = face;
		this.horizontal = new MetricLine(face.glyphCount());
		this.vertical = (face.vertical != null) ? new MetricLine(face.glyphCount()) : null;
		this.vorg = face.tables.get("VORG");
		this.origins = (this.vorg != null) ? new int[face.glyphCount()] : null;
	}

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

		final ByteBuffer data;

		int maxAdvance;

		int minStart = 32767;

		int minEnd = 32767;

		int extent = -32768;

		MetricLine(int n) {
			this.data = ByteBuffer.allocate(4 * n);
		}

		void add(int advance, int bearing, int size, boolean empty) {
			this.data.putShort(StaticFont.unsigned(advance)).putShort(StaticFont.signed(bearing));
			this.maxAdvance = Math.max(this.maxAdvance, advance);
			if (!empty) {
				this.minStart = Math.min(this.minStart, bearing);
				this.minEnd = Math.min(this.minEnd, advance - bearing - size);
				this.extent = Math.max(this.extent, bearing + size);
			}
		}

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
