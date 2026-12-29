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

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * Keep point numbers, component structure, and bytecode intact while varying coordinates.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
abstract class TrueTypeGlyphUtils {


	private TrueTypeGlyphUtils() {
	}

	static void write(VariableFace face, Map<String, byte[]> tables, StaticMetrics metrics) throws IOException {
		int count = face.glyphCount();
		ByteBuffer offsets = ByteBuffer.allocate(4 * (count + 1));
		Bytes source = face.tables.get("glyf");
		ByteArrayOutputStream data = new ByteArrayOutputStream(((source != null) ? source.length() : 0));
		ByteArrayOutputStream xs = new ByteArrayOutputStream();
		ByteArrayOutputStream ys = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(data);
		for (int id = 0; id < count; id++) {
			offsets.putInt(data.size());
			Glyf.Points outline = face.points(id);
			StaticMetrics.Bounds bounds = bounds(outline);
			metrics.glyph(id, face.advance(id, outline), bounds, outline);
			Glyf.Components parts = outline.composite;
			if (bounds.empty() && parts == null && outline.instructions == null) {
				continue;
			}
			out.writeShort((parts != null) ? -1 : StaticFont.signed(outline.ends.length));
			out.writeShort(bounds.left());
			out.writeShort(bounds.bottom());
			out.writeShort(bounds.right());
			out.writeShort(bounds.top());
			if (parts != null) {
				writeComponents(out, parts, outline.instructions);
			}
			else {
				writeContours(out, outline, xs, ys);
			}
			if ((data.size() & 1) != 0) {
				out.writeByte(0);
			}
		}
		if (data.size() == 0) {
			data.write(0);
		}
		tables.put("loca", offsets.putInt(data.size()).array());
		tables.put("glyf", data.toByteArray());
		tables.put("maxp", face.tables.copy("maxp"));
		StaticHintingUtils.freeze(face.tables, face.normalized, tables);
	}

	private static StaticMetrics.Bounds bounds(Glyf.Points outline) {
		if (outline.size() == 0) {
			return new StaticMetrics.Bounds(0, 0, 0, 0, true);
		}
		int left = StaticFont.signed(outline.x[0]);
		int right = left;
		int bottom = StaticFont.signed(outline.y[0]);
		int top = bottom;
		for (int i = 1; i < outline.size(); i++) {
			int x = StaticFont.signed(outline.x[i]);
			int y = StaticFont.signed(outline.y[i]);
			left = Math.min(left, x);
			right = Math.max(right, x);
			bottom = Math.min(bottom, y);
			top = Math.max(top, y);
		}
		return new StaticMetrics.Bounds(left, bottom, right, top, false);
	}

	private static void instructions(DataOutputStream out, @Nullable Bytes program) throws IOException {
		int len = (program != null) ? program.length() : 0;
		out.writeShort(StaticFont.unsigned(len));
		if (program != null) {
			program.writeTo(out);
		}
	}

	private static void writeComponents(DataOutputStream out, Glyf.Components parts, @Nullable Bytes program)
			throws IOException {
		Bytes in = parts.original();
		int at = Glyf.HEADER_SIZE;
		for (int i = 0; i < parts.offsets().size(); i++) {
			int flags = in.u16(at);
			int next = at + Glyf.size(flags);
			// Pinned components can overlap even when the variable source has no such flag.
			if (i == 0) {
				flags |= 0x400; // OVERLAP_COMPOUND
			}
			int copyFrom;
			if ((flags & 2) != 0) {
				// Using signed words also handles offsets that no longer fit in one byte.
				out.writeShort(flags | 1);
				out.writeShort(in.u16(at + 2));
				out.writeShort(StaticFont.signed(parts.offsets().x[i]));
				out.writeShort(StaticFont.signed(parts.offsets().y[i]));
				copyFrom = at + Glyf.matrixOffset(flags);
			}
			else {
				// Point-joined components keep the original point indices.
				out.writeShort(flags);
				copyFrom = at + 2;
			}
			for (int k = copyFrom; k < next; k++) {
				out.writeByte(in.u8(k));
			}
			at = next;
		}
		if (program != null) {
			instructions(out, program);
		}
	}

	private static void writeContours(DataOutputStream out, Glyf.Points outline, ByteArrayOutputStream xs,
			ByteArrayOutputStream ys) throws IOException {

		for (int end : outline.ends) {

			out.writeShort(StaticFont.unsigned(end));
		}
		instructions(out, outline.instructions);
		xs.reset();
		ys.reset();
		int x = 0;
		int y = 0;
		for (int i = 0; i < outline.size(); i++) {

			int newX = StaticFont.signed(outline.x[i]);
			int newY = StaticFont.signed(outline.y[i]);
			// Mark possible overlap on the first point. Merging contours would invalidate
			// hints.
			int flags = ((outline.on[i]) ? 1 : 0) | ((i == 0) ? 0x40 : 0);
			flags |= delta(xs, newX - x, 2, 16);
			flags |= delta(ys, newY - y, 4, 32);
			out.writeByte(flags);
			x = newX;
			y = newY;
		}
		xs.writeTo(out);
		ys.writeTo(out);
	}

	private static int delta(ByteArrayOutputStream out, int value, int small, int sameOrPositive) {
		if (value == 0) {
			return sameOrPositive;
		}
		if (Math.abs(value) <= 255) {
			out.write(Math.abs(value));
			return small | ((value > 0) ? sameOrPositive : 0);
		}
		short wide = StaticFont.signed(value);
		out.write(wide >> 8);
		out.write(wide);
		return 0;
	}

}
