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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * Evaluate CFF2 charstrings using their selected local subroutines and variation regions.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Cff2 {

	private static final int CHAR_STRINGS = 17;

	private static final int PRIVATE = 18;

	private static final int LOCAL_SUBRS = 19;

	private static final int VARIATION_INDEX = 22;

	private static final int VARIATION_STORE = 24;

	private static final int FONT_MATRIX = 1207;

	private static final int FD_ARRAY = 1236;

	private static final int FD_SELECT = 1237;

	private static final int STACK = 513;

	private final Bytes cff;

	private final Index glyphs;

	private final Index global;

	private final @Nullable Bytes select;

	private final @Nullable Index[] local;

	/**
	 * For each font dictionary, which part of the variation store its glyphs start with.
	 */
	private final int[] variationIndex;

	private final @Nullable VariationStore variations;

	final List<Map<Integer, double[]>> privateDicts = new ArrayList<>();


	Cff2(Bytes cff, double[] at, int glyphCount) {
		this.cff = cff;
		if (cff.u8(0) != 2 || cff.u8(1) != 0 || cff.u8(2) < 5) {
			throw new IllegalArgumentException("Invalid CFF2 header");
		}
		int start = cff.u8(2);
		int size = cff.u16(3);
		Map<Integer, double[]> top = dict(cff.part(start, size));
		this.global = new Index(cff, start + size);
		this.glyphs = new Index(cff, offset(top, CHAR_STRINGS));
		if (this.glyphs.count != glyphCount) {
			throw new IllegalArgumentException("CFF2 glyph count mismatch");
		}
		double[] matrix = top.get(FONT_MATRIX);
		if (matrix != null && (matrix.length != 6 || matrix[0] != matrix[3] || matrix[0] <= 0 || matrix[1] != 0 ||
				matrix[2] != 0 || matrix[4] != 0 || matrix[5] != 0)) {
			throw new IllegalArgumentException("Unsupported CFF2 matrix");
		}
		this.variations = top.containsKey(VARIATION_STORE) ?
				new VariationStore(cff.from(offset(top, VARIATION_STORE) + 2), at) : null;
		Index fonts = new Index(cff, offset(top, FD_ARRAY));
		if (fonts.count < 1 || fonts.count > 256) {
			throw new IllegalArgumentException("CFF1 supports at most 256 font dictionaries");
		}
		this.local = new Index[fonts.count];
		this.variationIndex = new int[fonts.count];
		for (int i = 0; i < this.local.length; i++) {
			readPrivate(dict(fonts.get(i)), i);
		}
		this.select = top.containsKey(FD_SELECT) ? cff.from(offset(top, FD_SELECT)) : null;
		if (this.select == null && fonts.count > 1) {
			throw new IllegalArgumentException("Missing FDSelect");
		}
	}

	private static int offset(Map<Integer, double[]> dict, int key) {
		double[] value = dict.get(key);
		if (value == null || value.length == 0) {
			throw new IllegalArgumentException("table 'CFF2' has no entry " + key);
		}
		return (int) value[0];
	}

	private void readPrivate(Map<Integer, double[]> font, int i) {
		double[] range = font.get(PRIVATE);
		if (range == null || range.length < 2) {
			this.privateDicts.add(Map.of());
			return;
		}
		Map<Integer, double[]> dict = dict(this.cff.part((int) range[1], (int) range[0]));
		double[] subrs = dict.remove(LOCAL_SUBRS);
		this.local[i] = (subrs == null || subrs.length == 0) ? null :
				new Index(this.cff, (int) range[1] + (int) subrs[0]);
		double[] index = dict.remove(VARIATION_INDEX);
		this.privateDicts.add(dict);
		this.variationIndex[i] = (index == null || index.length == 0) ? 0 : (int) index[0];
	}


	/**
	 * Decode a dictionary using the operator as the key.
	 * @param in the encoded dictionary
	 * @return the operands by operator, using 1200 plus the second byte for escaped operators
	 */
	private Map<Integer, double[]> dict(Bytes in) {
		Map<Integer, double[]> dict = new LinkedHashMap<>();
		int part = 0;
		double[] stack = new double[STACK];
		double[] deltas = new double[STACK];
		int n = 0;
		Reader reader = new Reader(in);
		while (reader.hasRemaining()) {
			int b = reader.next();
			// Some early CFF2 tables include the deprecated maxstack operator (25).
			if (b > 25) {
				double value = reader.dictNumber(b);
				if (n == stack.length) {
					throw new IllegalArgumentException("table 'CFF2' is broken");
				}
				stack[n++] = value;
			}
			else if (b == 23) {
				n = blend(stack, n, part, deltas);
			}
			else {
				int key = (b == 12) ? 1200 + reader.next() : b;
				if (key == VARIATION_INDEX) {
					part = privateVariationIndex(stack, n);
				}
				dict.put(key, dictValues(key, stack, deltas, n));
				Arrays.fill(deltas, 0, n, 0);
				n = 0;
			}
		}
		return dict;
	}

	private static int privateVariationIndex(double[] stack, int n) {
		if (n != 1 || stack[0] != (int) stack[0]) {
			throw new IllegalArgumentException("Invalid CFF2 Private DICT vsindex");
		}
		return (int) stack[0];
	}

	private static double[] dictValues(int key, double[] stack, double[] deltas, int n) {
		// DICT arrays encode relative defaults, but variation deltas are per absolute
		// coordinate. Re-difference the resolved values before writing the CFF1 DICT.
		boolean array = key >= 6 && key <= 9 || key == 1212 || key == 1213;
		double[] values = new double[n];
		for (int i = 0; i < n; i++) {
			values[i] = stack[i] + deltas[i] - ((array && i > 0) ? deltas[i - 1] : 0);
		}
		return values;
	}

	private int fontOf(int glyph) {
		if (this.select == null) {
			return 0;
		}
		int format = this.select.u8(0);
		if (format == 0) {
			return this.select.u8(1 + glyph);
		}
		if (format != 3 && format != 4) {
			throw new IllegalArgumentException("Unsupported FDSelect");
		}
		int width = (format == 3) ? 1 : 2;
		int start = 1 + width * 2;
		int low = 0;
		int high = this.select.unsigned(1, 2 * width);
		if (high <= 0 || high > (this.select.length() - start) / (3 * width)) {
			throw new IllegalArgumentException("Invalid FDSelect ranges");
		}
		while (low + 1 < high) {
			int mid = (low + high) >>> 1;
			if (this.select.unsigned(start + 3 * width * mid, width * 2) <= glyph) {
				low = mid;
			}
			else {
				high = mid;
			}
		}
		return this.select.unsigned(start + (3 * low + 2) * width, width);
	}

	int draw(int glyph, StaticCffUtils.Pen pen) {
		int font = fontOf(glyph);
		if (font >= this.local.length) {
			throw new IllegalArgumentException("Invalid CFF2 font index");
		}
		Program program = new Program(pen, font);
		program.run(this.glyphs.get(glyph), 0);
		if (program.n != 0) {
			throw program.broken();
		}
		return font;
	}

	/**
	 * Interpolate a run of DICT or charstring operands in place.
	 * @param values the operand stack
	 * @param n number of operands
	 * @param part variation data index
	 * @param dictDeltas separate dictionary delta storage, or null for a charstring
	 * @return the new stack size
	 */
	private int blend(double[] values, int n, int part, double @Nullable [] dictDeltas) {
		if (this.variations == null || n == 0) {
			throw new IllegalArgumentException("Invalid CFF2 blend");
		}
		int count = (int) values[--n];
		int regions = this.variations.regions(part);
		if (count != values[n] || count <= 0 || count > n || n < count * (regions + 1)) {
			throw new IllegalArgumentException("Invalid CFF2 blend operands");
		}
		int first = n - count * (regions + 1);
		for (int i = 0; i < count; i++) {
			double delta = 0;
			for (int r = 0; r < regions; r++) {
				delta += values[first + count + i * regions + r] * this.variations.share(part, r);
			}
			if (dictDeltas == null) {
				values[first + i] += delta;
			}
			else {
				dictDeltas[first + i] = VariationUtils.round(delta);
			}
		}
		return first + count;
	}


	/**
	 * Read a DICT or charstring. Both share the compact integer encoding, but only
	 * DICTs contain long integers and reals, and only charstrings use fixed point.
	 */
	private static final class Reader {

		private final Bytes in;

		private int at;

		Reader(Bytes in) {
			this.in = in;
		}

		boolean hasRemaining() {
			return this.at < this.in.length();
		}

		int next() {
			return this.in.u8(this.at++);
		}

		Bytes mask(int length) {
			Bytes value = this.in.part(this.at, length);
			this.at += length;
			return value;
		}

		double dictNumber(int b) {
			if (b == 29) {
				int value = this.in.i32(this.at);
				this.at += 4;
				return value;
			}
			if (b == 30) {
				StringBuilder text = new StringBuilder();
				boolean more;
				do {
					int two = next();
					more = nibble(two >> 4, text) && nibble(two & 15, text);
				}
				while (more);
				return Double.parseDouble(text.toString());
			}
			return integer(b);
		}

		double charStringNumber(int b) {
			if (b == 255) {
				double value = this.in.fixed(this.at);
				this.at += 4;
				return value;
			}
			return integer(b);
		}

		private int integer(int b) {
			if (b == 28) {
				int value = this.in.i16(this.at);
				this.at += 2;
				return value;
			}
			if (b < 32 || b > 254) {
				throw new IllegalArgumentException("table 'CFF2' is broken");
			}
			if (b <= 246) {
				return b - 139;
			}
			if (b <= 250) {
				return (b - 247) * 256 + next() + 108;
			}
			return -(b - 251) * 256 - next() - 108;
		}

		private static boolean nibble(int v, StringBuilder text) {
			if (v == 15) {
				return false;
			}
			switch (v) {
				case 10 -> text.append('.');
				case 11 -> text.append('E');
				case 12 -> text.append("E-");
				case 13, 14 -> text.append('-');
				default -> text.append(v);
			}
			return true;
		}

	}


	/**
	 * Pieces of different size, one after the other.
	 */
	private static final class Index {

		private final Bytes in;

		/** Where the offsets start, after the size of these. */
		private final int at;

		private final int size;

		final int count;

		Index(Bytes in, int start) {
			this.in = in;
			this.count = in.u32(start);
			this.at = start + 5;
			this.size = (this.count == 0) ? 0 : in.u8(start + 4);
			if (this.count != 0 && (this.size < 1 || this.size > 4 ||
					this.count >= (in.length() - this.at) / this.size ||
					offset(0) != 1 || offset(this.count) < 1 || offset(this.count) > in.length() - base())) {
				throw new IllegalArgumentException("Invalid CFF2 INDEX");
			}
		}

		private int base() {
			return this.at - 1 + this.size * (this.count + 1);
		}

		private int offset(int i) {
			return this.in.unsigned(this.at + this.size * i, this.size);
		}

		int subroutineBias() {
			if (this.count < 1240) {
				return 107;
			}
			return (this.count < 33900) ? 1131 : 32768;
		}

		Bytes get(int i) {
			if (i < 0 || i >= this.count) {
				throw new IllegalArgumentException("no entry " + i + " in table 'CFF2'");
			}
			return this.in.part(base() + offset(i), offset(i + 1) - offset(i));
		}

	}


	/**
	 * Interpret a single glyph program and its subroutines.
	 */
	private final class Program {

		private final StaticCffUtils.Pen pen;

		private final @Nullable Index subrs;

		private final double[] stack = new double[STACK];

		private int part;

		private int n;

		private double x;

		private double y;

		private boolean open;

		private int hints;

		Program(StaticCffUtils.Pen pen, int font) {
			this.pen = pen;
			this.subrs = Cff2.this.local[font];
			this.part = Cff2.this.variationIndex[font];
		}

		private void push(double v) {
			if (this.n == this.stack.length) {
				throw broken();
			}
			this.stack[this.n++] = v;
		}

		private int operand() {
			if (this.n == 0) {
				throw broken();
			}
			double value = this.stack[--this.n];
			if (value != (int) value) {
				throw broken();
			}
			return (int) value;
		}

		private IllegalArgumentException broken() {
			return new IllegalArgumentException("a glyph in table 'CFF2' is broken");
		}

		private void move(int op) {
			if (this.n != ((op == 21) ? 2 : 1)) {
				throw broken();
			}
			this.x += (op == 4) ? 0 : this.stack[0];
			this.y += (op == 22) ? 0 : this.stack[this.n - 1];
			this.pen.moveTo(this.x, this.y);
			this.open = true;
			this.n = 0;
		}

		private void line(double dx, double dy) {
			this.x += dx;
			this.y += dy;
			this.pen.lineTo(this.x, this.y);
		}

		private void curve(double dx1, double dy1, double dx2, double dy2, double dx3, double dy3) {
			double x1 = this.x + dx1;
			double y1 = this.y + dy1;
			double x2 = x1 + dx2;
			double y2 = y1 + dy2;
			this.x = x2 + dx3;
			this.y = y2 + dy3;
			this.pen.cubicTo(x1, y1, x2, y2, this.x, this.y);
		}

		private void needOpen() {
			if (!this.open) {
				throw broken();
			}
		}

		void run(Bytes in, int depth) {
			if (depth > 10) {
				throw broken();
			}
			Reader reader = new Reader(in);
			while (reader.hasRemaining()) {
				int op = reader.next();
				if (op >= 32 || op == 28) {
					push(reader.charStringNumber(op));
					continue;
				}
				switch (op) {
					case 1, 3, 18, 23, 19, 20 -> hints(op, reader);
					case 12 -> flex(reader.next());
					case 21, 22, 4 -> move(op);
					case 10 -> call(this.subrs, depth);
					case 29 -> call(Cff2.this.global, depth);
					case 15 -> {
						if (Cff2.this.variations == null || this.n != 1) {
							throw broken();
						}
						this.part = operand();
					}
					case 16 -> this.n = blend(this.stack, this.n, this.part, null);
					default -> draw(op);
				}
			}
		}

		private void call(@Nullable Index index, int depth) {
			if (index == null) {
				throw broken();
			}
			run(index.get(operand() + index.subroutineBias()), depth + 1);
		}

		private void hints(int op, Reader reader) {
			boolean mask = op == 19 || op == 20;
			if (this.n % 2 != 0 || (!mask && this.n == 0) || (this.open && this.n != 0)) {
				throw broken();
			}
			if (this.n + ((this.hints == 0) ? 1 : 0) > 48) {
				throw new IllegalArgumentException("CFF1 stem operand stack exceeds 48");
			}
			this.hints += this.n / 2;
			if (this.hints == 0 || this.hints > 96) {
				throw broken();
			}
			int length = mask ? (this.hints + 7) / 8 : 0;
			this.pen.hints(op, this.stack, this.n, reader.mask(length));
			this.n = 0;
		}

		private void draw(int op) {
			needOpen();
			if (op >= 26 && (this.n < 4 || this.n % 4 > 1)) {
				throw broken();
			}
			switch (op) {
				case 5 -> lines(this.n);
				case 6, 7 -> alternatingLines(op);
				case 8 -> curves(this.n);
				case 24 -> {
					curves(this.n - 2);
					line(this.stack[this.n - 2], this.stack[this.n - 1]);
				}
				case 25 -> {
					lines(this.n - 6);
					curveAt(this.n - 6);
				}
				case 26, 27 -> alignedCurves(op);
				case 30, 31 -> alternatingCurves(op);
				default -> throw broken();
			}
			this.n = 0;
		}

		private void lines(int count) {
			if (count <= 0 || count % 2 != 0) {
				throw broken();
			}
			for (int i = 0; i < count; i += 2) {
				line(this.stack[i], this.stack[i + 1]);
			}
		}

		private void alternatingLines(int op) {
			if (this.n == 0) {
				throw broken();
			}
			boolean horizontal = op == 6;
			for (int i = 0; i < this.n; i++, horizontal = !horizontal) {
				double step = this.stack[i];
				line(horizontal ? step : 0, horizontal ? 0 : step);
			}
		}

		private void curves(int count) {
			if (count <= 0 || count % 6 != 0) {
				throw broken();
			}
			for (int i = 0; i < count; i += 6) {
				curveAt(i);
			}
		}

		private void curveAt(int i) {
			double[] s = this.stack;
			curve(s[i], s[i + 1], s[i + 2], s[i + 3], s[i + 4], s[i + 5]);
		}

		private void alignedCurves(int op) {
			double[] s = this.stack;
			// The first curve may start with a displacement along the other axis.
			int start = this.n % 4;
			double offset = (start == 1) ? s[0] : 0;
			for (int i = start; i < this.n; i += 4) {
				if (op == 26) {
					curve(offset, s[i], s[i + 1], s[i + 2], 0, s[i + 3]);
				}
				else {
					curve(s[i], offset, s[i + 1], s[i + 2], s[i + 3], 0);
				}
				offset = 0;
			}
		}

		private void alternatingCurves(int op) {
			double[] s = this.stack;
			boolean horizontal = op == 31;
			for (int i = 0; i + 4 <= this.n; i += 4, horizontal = !horizontal) {
				double last = (this.n - i == 5) ? s[i + 4] : 0;
				if (horizontal) {
					curve(s[i], 0, s[i + 1], s[i + 2], last, s[i + 3]);
				}
				else {
					curve(0, s[i], s[i + 1], s[i + 2], s[i + 3], last);
				}
			}
		}

		private void beginFlex(int op, int expected) {
			if (this.n != expected) {
				throw broken();
			}
			this.pen.beginFlex(op, this.stack, this.n);
		}

		/**
		 * Preserve flex controls while computing the curve bounds and final point.
		 * @param op the flex operator
		 */
		private void flex(int op) {
			needOpen();
			double[] s = this.stack;
			switch (op) {
				case 34 -> {
					beginFlex(op, 7);
					curve(s[0], 0, s[1], s[2], s[3], 0);
					curve(s[4], 0, s[5], -s[2], s[6], 0);
				}
				case 35 -> {
					beginFlex(op, 13);
					curveAt(0);
					curveAt(6);
				}
				case 36 -> {
					beginFlex(op, 9);
					curve(s[0], s[1], s[2], s[3], s[4], 0);
					curve(s[5], 0, s[6], s[7], s[8], -(s[1] + s[3] + s[7]));
				}
				case 37 -> {
					beginFlex(op, 11);
					double dx = s[0] + s[2] + s[4] + s[6] + s[8];
					double dy = s[1] + s[3] + s[5] + s[7] + s[9];
					boolean flat = Math.abs(dx) > Math.abs(dy);
					curveAt(0);
					curve(s[6], s[7], s[8], s[9], flat ? s[10] : -dx, flat ? -dy : s[10]);
				}
				default -> throw broken();
			}
			this.pen.endFlex();
			this.n = 0;
		}

	}

}
