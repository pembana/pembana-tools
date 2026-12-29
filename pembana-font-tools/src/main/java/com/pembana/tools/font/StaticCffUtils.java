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
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.pembana.tools.font.StaticMetrics.Bounds;

/**
 * Emit static Type 2 charstrings as a CID-keyed CFF1 font, with CID equal to glyph ID.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
abstract class StaticCffUtils {


	private StaticCffUtils() {
	}

	static Result freeze(Bytes cff2, double[] normalized, int unitsPerEm, int[] advances, String psName) {
		int count = advances.length;
		if (count == 0 || count > 65535 || unitsPerEm < 16 || unitsPerEm > 16384) {
			throw new IllegalArgumentException("Invalid CFF metrics");
		}
		Cff2 reader = new Cff2(cff2, normalized, count);
		Bounds[] bounds = new Bounds[count];
		byte[][] programs = new byte[count][];
		byte[] fonts = new byte[count];
		// The Type 2 width operand is a signed difference from the nominal width.
		int nominal = (Arrays.stream(advances).max().orElseThrow() > 32767) ? 32768 : 0;
		for (int id = 0; id < count; id++) {
			if (advances[id] < 0 || advances[id] > 65535) {
				throw new IllegalArgumentException("Invalid CFF advance");
			}
			Pen pen = new Pen(advances[id] - nominal);
			fonts[id] = (byte) reader.draw(id, pen);
			programs[id] = pen.finish();
			bounds[id] = pen.bounds();
		}
		byte[][] dictionaries = reader.privateDicts.stream()
			.map((dict) -> privateDict(dict, nominal))
			.toArray(byte[][]::new);
		return new Result(write(psName, unitsPerEm, dictionaries, fonts, programs, bounds), bounds);
	}

	private static void index(ByteBuffer out, byte[]... entries) {
		out.putShort((short) entries.length);
		if (entries.length == 0) {
			return;
		}
		out.put((byte) 4).putInt(1);
		int offset = 1;
		for (byte[] entry : entries) {
			offset += entry.length;
			out.putInt(offset);
		}
		for (byte[] entry : entries) {
			out.put(entry);
		}
	}

	private static void integer(ByteBuffer out, int value) {
		out.put((byte) 29).putInt(value);
	}

	/**
	 * Encode the scale as a CFF real with two digits per byte.
	 * @param out the dictionary buffer
	 * @param unitsPerEm the font design grid size
	 */
	private static void scale(ByteBuffer out, int unitsPerEm) {
		BigDecimal scale = BigDecimal.ONE.divide(BigDecimal.valueOf(unitsPerEm), MathContext.DECIMAL64);
		real(out, scale);
	}

	private static void real(ByteBuffer out, BigDecimal value) {
		String digits = value.toPlainString().replace('.', 'a').replace('-', 'e') + "ff";
		out.put((byte) 30);
		for (int i = 0; i + 1 < digits.length(); i += 2) {
			out.put((byte) Integer.parseInt(digits.substring(i, i + 2), 16));
		}
	}

	/**
	 * Write a CFF1 private dictionary with resolved hint values.
	 * @param dict the resolved private dictionary
	 * @param nominal nominal glyph advance
	 * @return the encoded dictionary
	 */
	private static byte[] privateDict(Map<Integer, double[]> dict, int nominal) {
		ByteBuffer out = ByteBuffer.allocate(65535);
		for (Map.Entry<Integer, double[]> item : dict.entrySet()) {
			int op = item.getKey();
			int limit = switch (op) {
				case 6, 8 -> 14;
				case 7, 9 -> 10;
				case 1212, 1213 -> 12;
				case 10, 11, 1209, 1210, 1211, 1217, 1218 -> 1;
				default -> throw new IllegalArgumentException("Unsupported CFF2 Private DICT key " + op);
			};
			double[] values = item.getValue();
			if (values.length > limit) {
				throw new IllegalArgumentException("Invalid CFF hint count");
			}
			for (double value : values) {
				if (value == (int) value) {
					integer(out, (int) value);
				}
				else {
					real(out, BigDecimal.valueOf(value));
				}
			}
			if (op >= 1200) {
				out.put((byte) 12).put((byte) (op - 1200));
			}
			else {
				out.put((byte) op);
			}
		}
		integer(out, nominal);
		out.put((byte) 21); // nominalWidthX
		return Arrays.copyOf(out.array(), out.position());
	}

	private static byte[] postScriptName(String name) {
		if (name.isEmpty() || name.length() > 127) {
			throw new IllegalArgumentException("Invalid CFF PostScript name");
		}
		for (int i = 0; i < name.length(); i++) {
			char ch = name.charAt(i);
			if (ch < '!' || ch > '~' || "[](){}<>/%".indexOf(ch) >= 0) {
				throw new IllegalArgumentException("Invalid CFF PostScript name");
			}
		}
		return name.getBytes(StandardCharsets.US_ASCII);
	}

	private static byte[] write(String name, int unitsPerEm, byte[][] dictionaries, byte[] fonts, byte[][] programs,
			Bounds[] bounds) {

		byte[] ps = postScriptName(name);
		int count = programs.length;
		// Reserve space for the header, strings, dictionaries, FDSelect and INDEX offsets.
		int size = Math.addExact(
				1024 + 5 * count + 160 * dictionaries.length +
						Arrays.stream(dictionaries).mapToInt((d) -> d.length).sum(),
				Math.toIntExact(Arrays.stream(programs).mapToLong((p) -> p.length).sum()));
		ByteBuffer out = ByteBuffer.allocate(size);
		out.putInt(0x01000404);
		index(out, ps);

		// Write the one-entry Top DICT INDEX directly so absolute offsets can be patched in
		// place.
		out.putShort((short) 1).put((byte) 4).putInt(1);
		int end = out.position();
		out.putInt(0);
		integer(out, 391);
		integer(out, 392);
		integer(out, 0);
		out.putShort((short) 0x0c1e); // ROS
		integer(out, count);
		out.putShort((short) 0x0c22); // CIDCount
		if (unitsPerEm != 1000) {
			scale(out, unitsPerEm);
			integer(out, 0);
			integer(out, 0);
			scale(out, unitsPerEm);
			integer(out, 0);
			integer(out, 0);
			out.putShort((short) 0x0c07); // FontMatrix
		}
		Range x = new Range();
		Range y = new Range();
		for (Bounds valueBounds : bounds) {
			if (valueBounds.empty()) {
				continue;
			}
			x.add(valueBounds.left());
			x.add(valueBounds.right());
			y.add(valueBounds.bottom());
			y.add(valueBounds.top());
		}
		if (x.min > x.max) {
			x.add(0);
			y.add(0);
		}
		for (double v : new double[] { x.min, y.min, x.max, y.max }) {
			integer(out, (int) v);
		}
		out.put((byte) 5); // FontBBox
		int charset = offset(out);
		out.put((byte) 15);
		int charStrings = offset(out);
		out.put((byte) 17);
		int fdArray = offset(out);
		out.putShort((short) 0x0c24);
		int fdSelect = offset(out);
		out.putShort((short) 0x0c25);
		out.putInt(end, out.position() - (end + 4) + 1);
		byte[][] strings = new byte[dictionaries.length + 2][];
		strings[0] = "Adobe".getBytes(StandardCharsets.US_ASCII);
		strings[1] = "Identity".getBytes(StandardCharsets.US_ASCII);
		for (int i = 0; i < dictionaries.length; i++) {
			String fdName = name.substring(0, Math.min(name.length(), 120)) + "-FD" + i;
			strings[i + 2] = (dictionaries.length == 1) ? ps : fdName.getBytes(StandardCharsets.US_ASCII);
		}
		index(out, strings);
		index(out); // No global subroutines

		out.putInt(charset, out.position());
		if (count == 1) {
			out.put((byte) 0);
		}
		else {
			out.put((byte) 2).putShort((short) 1).putShort((short) (count - 2));
		}
		out.putInt(fdSelect, out.position());
		out.put((byte) 0).put(fonts); // FDSelect format 0
		byte[][] fds = new byte[dictionaries.length][];
		for (int i = 0; i < dictionaries.length; i++) {
			ByteBuffer fd = ByteBuffer.allocate(18);
			integer(fd, 393 + i);
			fd.putShort((short) 0x0c26); // FontName
			integer(fd, dictionaries[i].length);
			integer(fd, out.position());
			fd.put((byte) 18);
			fds[i] = fd.array();
			out.put(dictionaries[i]);
		}
		out.putInt(fdArray, out.position());
		index(out, fds);
		out.putInt(charStrings, out.position());
		index(out, programs);
		return Arrays.copyOf(out.array(), out.position());
	}

	private static int offset(ByteBuffer out) {
		integer(out, 0);
		return out.position() - 4;
	}


	/**
	 * Hold the static CFF data and individual glyph bounds.
	 * @param cff the encoded CFF1 table
	 * @param bounds bounding boxes in glyph order
	 */
	record Result(byte[] cff, Bounds[] bounds) {

		@Override
		public boolean equals(@Nullable Object other) {
			return other instanceof Result(byte[] data, Bounds[] boxes) && Arrays.equals(this.cff, data) &&
					Arrays.equals(this.bounds, boxes);
		}

		@Override
		public int hashCode() {
			return 31 * Arrays.hashCode(this.cff) + Arrays.hashCode(this.bounds);
		}

		@Override
		public String toString() {
			return "Result[cff=" + this.cff.length + " bytes, bounds=" + this.bounds.length +
					" glyphs, hash=" + hashCode() + "]";
		}

	}


	/**
	 * Extrema of a cubic Bézier segment along one coordinate, including both endpoints.
	 */
	private static final class Range {

		double min = Double.POSITIVE_INFINITY;

		double max = Double.NEGATIVE_INFINITY;

		void add(double value) {
			this.min = Math.min(this.min, value);
			this.max = Math.max(this.max, value);
		}

		void cubic(double p0, double p1, double p2, double p3) {
			add(p0);
			add(p3);
			// The derivative vanishes where a*t^2 + 2*b*t + c = 0.
			double a = p3 - 3 * p2 + 3 * p1 - p0;
			double b = p2 - 2 * p1 + p0;
			double c = p1 - p0;
			if (a == 0) {
				if (b != 0) {
					at(-c / (2 * b), p0, p1, p2, p3);
				}
			}
			else if (b * b > a * c) {
				double root = Math.sqrt(b * b - a * c);
				at((-b + root) / a, p0, p1, p2, p3);
				at((-b - root) / a, p0, p1, p2, p3);
			}
		}

		private void at(double t, double p0, double p1, double p2, double p3) {
			if (t <= 0 || t >= 1) {
				return;
			}
			double s = 1 - t;
			add(s * s * s * p0 + 3 * s * t * (s * p1 + t * p2) + t * t * t * p3);
		}

	}


	/**
	 * Never overflow Type 2's 48-operand stack. Emit one move, line, or cubic per
	 * operator.
	 */
	static final class Pen {

		private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

		private final Range horizontal = new Range();

		private final Range vertical = new Range();

		private double x;

		private double y;

		private long lastX;

		private long lastY;

		private boolean flex;

		Pen(int width) {
			number((long) width << 16);
		}

		private void number(long fixed) {
			if (fixed < Integer.MIN_VALUE || fixed > Integer.MAX_VALUE) {
				throw new IllegalArgumentException("CFF1 operand exceeds signed 16.16 range");
			}
			int v = (int) fixed >> 16;
			if ((fixed & 65535) != 0) {
				this.bytes.write(255);
				this.bytes.write((int) (fixed >> 24));
				this.bytes.write((int) (fixed >> 16));
				this.bytes.write((int) (fixed >> 8));
				this.bytes.write((int) fixed);
			}
			else if (Math.abs(v) <= 107) {
				this.bytes.write(139 + v);
			}
			else if (Math.abs(v) <= 1131) {
				int n = Math.abs(v) - 108;
				this.bytes.write(((v > 0) ? 247 : 251) + (n >> 8));
				this.bytes.write(n);
			}
			else {
				this.bytes.write(28);
				this.bytes.write(v >> 8);
				this.bytes.write(v);
			}
		}

		void hints(int op, double[] values, int n, Bytes mask) {
			for (int i = 0; i < n; i++) {
				number(Math.round(values[i] * 65536));
			}
			this.bytes.write(op);
			for (int i = 0; i < mask.length(); i++) {
				this.bytes.write(mask.u8(i));
			}
		}

		void beginFlex(int op, double[] values, int n) {
			this.flex = true;
			for (int i = 0; i < n; i++) {
				long fixed = Math.round(values[i] * 65536);
				number(fixed);
				values[i] = fixed / 65536.0;
			}
			this.bytes.write(12);
			this.bytes.write(op);
		}

		void endFlex() {
			this.flex = false;
		}

		private void point(double px, double py) {
			// Quantize absolute coordinates before differencing, preventing cumulative drift.
			long fx = Math.round(px * 65536);
			long fy = Math.round(py * 65536);
			if (!this.flex) {
				number(fx - this.lastX);
				number(fy - this.lastY);
			}
			this.lastX = fx;
			this.lastY = fy;
			this.x = px;
			this.y = py;
			if (this.bytes.size() >= 65535) {
				throw new IllegalArgumentException("CFF1 charstring too long");
			}
		}

		void moveTo(double px, double py) {
			point(px, py);
			this.bytes.write(21);
		}

		void lineTo(double px, double py) {
			this.horizontal.add(this.x);
			this.horizontal.add(px);
			this.vertical.add(this.y);
			this.vertical.add(py);
			point(px, py);
			this.bytes.write(5);
		}

		void cubicTo(double x1, double y1, double x2, double y2, double x3, double y3) {
			this.horizontal.cubic(this.x, x1, x2, x3);
			this.vertical.cubic(this.y, y1, y2, y3);
			point(x1, y1);
			point(x2, y2);
			point(x3, y3);
			if (!this.flex) {
				this.bytes.write(8);
			}
		}

		Bounds bounds() {
			if (this.horizontal.min > this.horizontal.max) {
				return new Bounds(0, 0, 0, 0, true);
			}
			return new Bounds(VariationUtils.round(this.horizontal.min), VariationUtils.round(this.vertical.min),
					VariationUtils.round(this.horizontal.max), VariationUtils.round(this.vertical.max), false);
		}

		byte[] finish() {
			this.bytes.write(14);
			if (this.bytes.size() > 65535) {
				throw new IllegalArgumentException("CFF1 charstring too long");
			}
			return this.bytes.toByteArray();
		}

	}

}
