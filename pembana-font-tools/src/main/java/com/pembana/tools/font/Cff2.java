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
 * Draw each glyph by following a short program called a charstring. Its instructions
 * move a pen, draw lines and bend curves. The selected weight, width and other settings
 * determine how far the pen moves.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Cff2 {

	/** Dictionary key for the list of drawing programs, one per glyph. */
	private static final int CHAR_STRINGS = 17;

	/** Key giving the length and location of a font's private drawing settings. */
	private static final int PRIVATE = 18;

	/** Key locating reusable drawing instructions local to one font dictionary. */
	private static final int LOCAL_SUBRS = 19;

	/** Key selecting which group of variation adjustments to apply. */
	private static final int VARIATION_INDEX = 22;

	/** Key locating the data that describes how settings affect the drawing. */
	private static final int VARIATION_STORE = 24;

	/** Key describing how to scale and position coordinates in the font. */
	private static final int FONT_MATRIX = 1207;

	/** Key locating the list of font dictionaries that supply drawing settings. */
	private static final int FD_ARRAY = 1236;

	/** Key locating the mapping from each glyph to its font dictionary. */
	private static final int FD_SELECT = 1237;

	/** Maximum number of values waiting for a CFF2 instruction to use them. */
	private static final int STACK = 513;

	/** Complete CFF2 table, the starting point for offsets in the top dictionary. */
	private final Bytes cff;

	/** Drawing programs indexed by glyph number. */
	private final Index glyphs;

	/** Reusable instruction sequences available to every glyph. */
	private final Index global;

	/** Mapping from glyphs to font dictionaries, optional when there is only one dictionary. */
	private final @Nullable Bytes select;

	/** Reusable drawing programs for each font dictionary, with null for missing lists. */
	private final @Nullable Index[] local;

	/**
	 * Starting group of adjustments for the glyphs in each font dictionary.
	 */
	private final int[] variationIndex;

	/** How much each region of the design affects this drawing, when available. */
	private final @Nullable VariationStore variations;

	/** Resolved settings for each group of glyphs, ready to write to the static font. */
	final List<Map<Integer, double[]>> privateDicts = new ArrayList<>();


	/**
	 * Check the CFF2 header and locate the drawing programs, shared instructions and settings
	 * needed to draw each glyph at one position in the design.
	 * @param cff source CFF2 table
	 * @param at normalized axis settings
	 * @param glyphCount expected number of glyphs from the font's other tables
	 */
	Cff2(Bytes cff, double[] at, int glyphCount) {
		this.cff = cff;
		if (cff.u8(0) != 2 || cff.u8(1) != 0) {
			throw cff.invalid(0, "Invalid CFF2 version");
		}
		if (cff.u8(2) < 5) {
			throw cff.invalid(2, "Invalid CFF2 header size");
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

	/**
	 * Read the location of a required section from a dictionary entry.
	 * @param dict entries indexed by instruction number
	 * @param key entry naming the section
	 * @return byte offset stored as the first value
	 */
	private static int offset(Map<Integer, double[]> dict, int key) {
		double[] value = dict.get(key);
		if (value == null || value.length == 0) {
			throw new IllegalArgumentException("table 'CFF2' has no entry " + key);
		}
		return (int) value[0];
	}

	/**
	 * Load the settings shared by a group of glyphs. Keep local routines and the starting
	 * variation index separate from the values written to the static font.
	 * @param font font dictionary describing the group
	 * @param i index of the group
	 */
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

	/**
	 * Check that the variation selector has exactly one whole number.
	 * @param stack pending dictionary values
	 * @param n number of values available
	 * @return the selected variation group
	 */
	private static int privateVariationIndex(double[] stack, int n) {
		if (n != 1 || stack[0] != (int) stack[0]) {
			throw new IllegalArgumentException("Invalid CFF2 Private DICT vsindex");
		}
		return (int) stack[0];
	}

	/**
	 * Apply the chosen adjustments to a dictionary entry. For arrays stored as distances
	 * between successive positions, account for movement of both ends of each distance.
	 * @param key dictionary key
	 * @param stack original values
	 * @param deltas adjustments to the positions
	 * @param n number of values in this entry
	 * @return adjusted values in the original storage format
	 */
	private static double[] dictValues(int key, double[] stack, double[] deltas, int n) {
		// DICT arrays encode relative defaults, but variation deltas are per absolute
		// coordinate. Re-difference the resolved values before writing the CFF1 DICT.
		boolean array = (key >= 6 && key <= 9) || key == 1212 || key == 1213;
		double[] values = new double[n];
		for (int i = 0; i < n; i++) {
			values[i] = stack[i] + deltas[i] - ((array && i > 0) ? deltas[i - 1] : 0);
		}
		return values;
	}

	/**
	 * Find the settings for a glyph, searching ranges when several glyphs share an entry.
	 * @param glyph glyph index
	 * @return font dictionary index, zero when the mapping is omitted
	 */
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

	/**
	 * Run the instructions for one glyph and send the resulting shapes to the pen.
	 * @param glyph glyph index
	 * @param pen recipient of the drawing commands
	 * @return index of the font dictionary used to draw the glyph
	 */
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
	 * Combine the default values with the changes for the selected axis settings.
	 * Update drawing instructions in place. For dictionary entries, keep changes
	 * separate until the distances between neighboring values can be recalculated.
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

		/** Bytes of the dictionary or drawing program being read. */
		private final Bytes in;

		/** Position of the next unread byte. */
		private int at;

		/**
		 * Start at the first byte of a dictionary or drawing program.
		 * @param in encoded data to read
		 */
		Reader(Bytes in) {
			this.in = in;
		}

		/**
		 * Check whether another instruction or number can start here.
		 * @return whether any unread bytes remain
		 */
		boolean hasRemaining() {
			return this.at < this.in.length();
		}

		/**
		 * Consume the next byte as an unsigned number.
		 * @return a value from 0 to 255
		 */
		int next() {
			return this.in.u8(this.at++);
		}

		/**
		 * Read the bits selecting which pixel alignment instructions apply.
		 * @param length number of bytes in the selection mask
		 * @return the mask bytes
		 */
		Bytes mask(int length) {
			Bytes value = this.in.part(this.at, length);
			this.at += length;
			return value;
		}

		/**
		 * Decode a dictionary number, including decimal values packed two symbols per byte.
		 * @param b first byte, already consumed
		 * @return the decoded number
		 */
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

		/**
		 * Read a number from a glyph program, allowing both whole and fractional coordinates.
		 * @param b first byte, already consumed
		 * @return the drawing value
		 */
		double charStringNumber(int b) {
			if (b == 255) {
				double value = this.in.fixed(this.at);
				this.at += 4;
				return value;
			}
			return integer(b);
		}

		/**
		 * Read a whole number, using extra bytes only for larger magnitudes.
		 * @param b first byte of the encoded number
		 * @return the signed value
		 */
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

		/**
		 * Translate four bits of a decimal number into a digit, a sign or part of its exponent.
		 * @param v next four-bit symbol
		 * @param text text of the number assembled so far
		 * @return whether more symbols are needed
		 */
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

		/** Source bytes containing the list of offsets and the entries they locate. */
		private final Bytes in;

		/** Where the offsets start, after the size of these. */
		private final int at;

		/** Number of bytes used to store each offset, or zero for an empty list. */
		private final int size;

		/** Number of entries, excluding the final offset that marks the end of the last one. */
		final int count;

		/**
		 * Check that the list of offsets and the data it points to fit inside the source.
		 * @param in bytes containing the index
		 * @param start byte position of the entry count
		 */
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

		/**
		 * Account for CFF's convention of numbering the first data byte as one.
		 * @return position just before the first data byte
		 */
		private int base() {
			return this.at - 1 + this.size * (this.count + 1);
		}

		/**
		 * Read the stored offset of an entry or the end of the last entry.
		 * @param i offset number, from zero through the entry count
		 * @return one-based position within the data
		 */
		private int offset(int i) {
			return this.in.unsigned(this.at + this.size * i, this.size);
		}

		/**
		 * Find the adjustment that converts a compact subroutine call number into a list index.
		 * @return amount to add to the number in the drawing program
		 */
		int subroutineBias() {
			if (this.count < 1240) {
				return 107;
			}
			return (this.count < 33900) ? 1131 : 32768;
		}

		/**
		 * Locate an entry using its offset and the one immediately after it.
		 * @param i zero-based entry number
		 * @return a view of just that entry
		 */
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

		/** Receives the resolved lines, curves and instructions for the static glyph. */
		private final StaticCffUtils.Pen pen;

		/** Drawing routines available only to this glyph's group, if any. */
		private final @Nullable Index subrs;

		/** Numbers waiting to be used by the next drawing instruction. */
		private final double[] stack = new double[STACK];

		/** Current group of adjustments used to blend values at the selected settings. */
		private int part;

		/** Number of pending values on the stack. */
		private int n;

		/** Horizontal position from which the next stroke starts. */
		private double x;

		/** Vertical position from which the next stroke starts. */
		private double y;

		/** Whether a move has established a starting point for drawing. */
		private boolean open;

		/**
		 * Number of stem hints seen so far, which determines the length of each selection mask.
		 */
		private int hints;

		/**
		 * Start a glyph with the routines and variation settings of its font dictionary.
		 * @param pen recipient of drawing instructions
		 * @param font font dictionary index
		 */
		Program(StaticCffUtils.Pen pen, int font) {
			this.pen = pen;
			this.subrs = Cff2.this.local[font];
			this.part = Cff2.this.variationIndex[font];
		}

		/**
		 * Save a number for a later instruction, checking the stack limit first.
		 * @param v value to save
		 */
		private void push(double v) {
			if (this.n == this.stack.length) {
				throw broken();
			}
			this.stack[this.n++] = v;
		}

		/**
		 * Take the most recent number and require it to be a whole number.
		 * @return the integer removed from the stack
		 */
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

		/**
		 * Report an invalid sequence of glyph instructions.
		 * @return an exception identifying the CFF2 glyph data
		 */
		private IllegalArgumentException broken() {
			return new IllegalArgumentException("a glyph in table 'CFF2' is broken");
		}

		/**
		 * Start a new path by moving the pen without drawing a line.
		 * @param op instruction selecting a horizontal, vertical or two-axis move
		 */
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

		/**
		 * Draw a straight segment relative to the pen's current position.
		 * @param dx horizontal step
		 * @param dy vertical step
		 */
		private void line(double dx, double dy) {
			this.x += dx;
			this.y += dy;
			this.pen.lineTo(this.x, this.y);
		}

		/**
		 * Draw a cubic curve. The first two steps locate the points that control the bend and
		 * the last step reaches the end of the curve.
		 * @param dx1 horizontal step to the first control point
		 * @param dy1 vertical step to the first control point
		 * @param dx2 horizontal step between control points
		 * @param dy2 vertical step between control points
		 * @param dx3 horizontal step to the endpoint
		 * @param dy3 vertical step to the endpoint
		 */
		private void curve(double dx1, double dy1, double dx2, double dy2, double dx3, double dy3) {
			double x1 = this.x + dx1;
			double y1 = this.y + dy1;
			double x2 = x1 + dx2;
			double y2 = y1 + dy2;
			this.x = x2 + dx3;
			this.y = y2 + dy3;
			this.pen.cubicTo(x1, y1, x2, y2, this.x, this.y);
		}

		/** Reject an attempt to draw before the pen has a starting position. */
		private void needOpen() {
			if (!this.open) {
				throw broken();
			}
		}

		/**
		 * Interpret one drawing program or reusable routine. Calls share the pen and pending
		 * numbers, with a depth limit to stop runaway calls.
		 * @param in instruction bytes
		 * @param depth number of enclosing calls
		 */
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

		/**
		 * Run a shared or local drawing routine selected by the number on the stack.
		 * @param index available routines, or null if the font supplied none
		 * @param depth current nesting depth
		 */
		private void call(@Nullable Index index, int depth) {
			if (index == null) {
				throw broken();
			}
			run(index.get(operand() + index.subroutineBias()), depth + 1);
		}

		/**
		 * Check and forward instructions that keep strokes aligned to pixels. Each bit in a
		 * mask selects one of the stems described so far.
		 * @param op stem or mask instruction
		 * @param reader reader positioned at the optional mask bytes
		 */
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

		/**
		 * Dispatch a path instruction and clear its numbers once all segments have been drawn.
		 * @param op instruction identifying the sequence of lines or curves
		 */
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

		/**
		 * Draw one straight segment for each pair of horizontal and vertical steps.
		 * @param count number of stack values to use
		 */
		private void lines(int count) {
			if (count <= 0 || count % 2 != 0) {
				throw broken();
			}
			for (int i = 0; i < count; i += 2) {
				line(this.stack[i], this.stack[i + 1]);
			}
		}

		/**
		 * Draw a series of right-angle turns, with one distance per segment.
		 * @param op instruction indicating the direction of the first segment
		 */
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

		/**
		 * Draw one cubic curve for each group of three coordinate pairs.
		 * @param count number of stack values to use
		 */
		private void curves(int count) {
			if (count <= 0 || count % 6 != 0) {
				throw broken();
			}
			for (int i = 0; i < count; i += 6) {
				curveAt(i);
			}
		}

		/**
		 * Read the six steps for one curve from the pending values.
		 * @param i stack position of the first horizontal step
		 */
		private void curveAt(int i) {
			double[] s = this.stack;
			curve(s[i], s[i + 1], s[i + 2], s[i + 3], s[i + 4], s[i + 5]);
		}

		/**
		 * Draw curves whose first and last steps follow the same axis, allowing an extra
		 * sideways step at the start.
		 * @param op instruction choosing vertical or horizontal alignment
		 */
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

		/**
		 * Draw curves that alternate between horizontal and vertical starts. An extra final
		 * value can shift the last endpoint.
		 * @param op instruction selecting the first direction
		 */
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

		/**
		 * Validate and record a pair of curves that a renderer can simplify at small sizes.
		 * @param op type of flex instruction
		 * @param expected number of values this instruction requires
		 */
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
