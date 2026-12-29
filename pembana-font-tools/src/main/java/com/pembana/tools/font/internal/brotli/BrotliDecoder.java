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

package com.pembana.tools.font.internal.brotli;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Arrays;

import org.jspecify.annotations.Nullable;

import com.pembana.tools.font.FontLimits;

/**
 * Decompress Brotli streams (RFC 7932). Prefix codes are stored and decoded as in Mark Adler's
 * puff, with changes. See {@code META-INF/notices/puff.txt}.
 *
 * @author Gunnar Hillert
 * @since 1.0
 * @hidden
 */
public final class BrotliDecoder {

	// Leave room for VM array overhead even when a caller sets the largest possible limit.
	private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

	private static final int[] LENGTH_ORDER = { 1, 2, 3, 4, 0, 5, 17, 6, 16, 7, 8, 9, 10, 11, 12, 13, 14, 15 };

	private static final int[] LENGTH_BITS = { 2, 2, 2, 3, 2, 2, 2, 4, 2, 2, 2, 3, 2, 2, 2, 4 };

	private static final int[] LENGTH_VALUES = { 0, 4, 3, 2, 0, 4, 3, 1, 0, 4, 3, 2, 0, 4, 3, 5 };

	private static final int[] INSERT_CELLS = { 0, 0, 0, 0, 8, 8, 0, 16, 8, 16, 16 };

	private static final int[] COPY_CELLS = { 0, 8, 0, 8, 0, 8, 16, 0, 16, 8, 16 };

	private static final int[] INSERT_BITS = { 0, 0, 0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 7, 8, 9, 10, 12, 14,
			24 };

	private static final int[] COPY_BITS = { 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 7, 8, 9, 10, 24 };

	private static final int[] COUNT_BITS = { 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 6, 6, 7, 8, 9, 10, 11, 12,
			13, 24 };

	private static final int[] INSERT_BASE = bases(0, INSERT_BITS);

	private static final int[] COPY_BASE = bases(2, COPY_BITS);

	private static final int[] COUNT_BASE = bases(1, COUNT_BITS);

	/** For the last distances: which one, and what is added to it. */
	private static final int[] DISTANCE_INDEX = { 0, 1, 2, 3, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 1, 1 };

	private static final int[] RECENT_PLUS = { 0, 0, 0, 0, -1, 1, -2, 2, -3, 3, -1, 1, -2, 2, -3, 3 };

	/** By the length of a word, how many bits the number of such words has. */
	private static final int[] WORD_BITS = { 0, 0, 0, 0, 10, 10, 11, 11, 10, 10, 10, 10, 10, 9, 9, 8, 7, 7, 8, 7, 7, 6,
			6, 5, 5 };

	private static final VarHandle LITTLE_ENDIAN_INT =
			MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);

	private static final byte[] SIGNED_CONTEXT = signedContext();

	private static final byte[] WORDS = BrotliDictionaryUtils.builtIn();

	private final byte[] in;

	private final int end;

	/** Absolute bit offset in the source array. */
	private long position;

	private final byte[] out;

	private int size;

	private int window;

	private final int[] recent = { 16, 15, 11, 4 };

	// Count lengths as we read them. Each Code consumes the counts immediately.
	private final int[] lengthCounts = new int[16];

	private int newest = 3;


	private BrotliDecoder(byte[] in, int from, int length, int expected) {
		this.in = in;
		this.position = (long) from << 3;
		this.end = from + length;
		this.out = new byte[expected];
	}

	/**
	 * Decompress a bounded Brotli stream with {@link FontLimits#DEFAULT}.
	 * @param in the source buffer
	 * @param from first byte of the compressed stream
	 * @param length compressed size in bytes
	 * @param expected required output size
	 * @return the uncompressed bytes
	 * @throws IllegalArgumentException for an invalid input range, malformed stream or incorrect output size
	 */
	public static byte[] decompress(byte[] in, int from, int length, int expected) {
		return decompress(in, from, length, expected, FontLimits.DEFAULT);
	}

	/**
	 * Decode to a fixed buffer only after checking the full table size before narrowing.
	 * Each meta-block must fit the remaining space in that buffer.
	 * @param in the source buffer
	 * @param from first byte of the compressed stream
	 * @param length compressed size in bytes
	 * @param expected total transformed table length in bytes
	 * @param limits maximum input and decoded byte counts
	 * @return the uncompressed bytes
	 * @throws IllegalArgumentException for invalid ranges, exceeded limits or malformed data
	 */
	public static byte[] decompress(byte[] in, int from, int length, long expected, FontLimits limits) {
		if (from < 0 || length <= 0 || from > in.length - length || expected < 0) {
			throw new IllegalArgumentException("Invalid Brotli input range or output size");
		}
		if (length > limits.maxInputBytes() || expected > limits.maxDecodedBytes()) {
			throw new IllegalArgumentException("Brotli stream exceeds font byte limits");
		}
		if (expected > MAX_ARRAY_SIZE) {
			throw new IllegalArgumentException("Brotli output exceeds the supported array size");
		}
		BrotliDecoder decoder = new BrotliDecoder(in, from, length, (int) expected);
		decoder.run();
		return decoder.out;
	}

	private static int[] bases(int first, int[] bits) {
		int[] bases = new int[bits.length];
		int base = first;
		for (int i = 0; i < bases.length; i++) {
			bases[i] = base;
			base += 1 << bits[i];
		}
		return bases;
	}

	private static IllegalArgumentException broken() {
		return new IllegalArgumentException("Brotli data is broken");
	}

	/**
	 * Peek at up to 24 bits. Even at bit offset seven, a four-byte word holds
	 * the longest read. The last word is zero-padded for prefix lookup only.
	 * The final position check rejects streams that consume any padding.
	 * @return the upcoming bits with the next bit in the least significant position
	 */
	private int peek() {
		int offset = (int) (this.position >>> 3);
		int word = (this.end - offset >= Integer.BYTES) ? (int) LITTLE_ENDIAN_INT.get(this.in, offset) : tail(offset);
		return word >>> ((int) this.position & 7);
	}

	private int tail(int offset) {
		if (offset > this.end) {
			throw broken();
		}
		int word = 0;
		for (int i = this.end - 1; i >= offset; i--) {
			word = (word << 8) | (this.in[i] & 0xFF);
		}
		return word;
	}

	private int bits(int n) {
		int value = peek() & ((1 << n) - 1);
		this.position += n;
		return value;
	}

	// RFC 7932 requires zero fill bits at byte boundaries, including the end of the stream.
	private void alignToByte() {
		if (bits(-(int) this.position & 7) != 0) {
			throw broken();
		}
	}

	// Reserve the whole byte range before skipping metadata or copying an uncompressed block.
	private int takeAlignedBytes(int length) {
		alignToByte();
		int start = (int) (this.position >>> 3);
		if (length > this.end - start) {
			throw broken();
		}
		this.position += (long) length << 3;
		return start;
	}

	private void put(int b) {
		if (this.size == this.out.length) {
			throw broken();
		}
		this.out[this.size++] = (byte) b;
	}

	private int symbol(Code valueCode) {
		int bits = peek();
		int entry = valueCode.table[bits & valueCode.mask];
		if (entry < 0) {
			int branch = -entry;
			int suffix = (bits >>> Code.ROOT_BITS) & ((1 << (branch & 15)) - 1);
			entry = valueCode.table[(branch >>> 4) + suffix];
		}
		this.position += entry & 15;
		return entry >>> 4;
	}

	private Code code(int alphabet) {
		return code(new byte[alphabet]);
	}

	private Code code(byte[] lengths) {
		int skip = bits(2);
		if (skip == 1) {
			simpleCode(lengths);
			return new Code(lengths, lengths.length, this.lengthCounts);
		}
		// The unencoded tail consists of zero lengths and needs no table entries.
		int limit = readLengths(lengths, skip);
		return new Code(lengths, limit, this.lengthCounts);
	}

	private void simpleCode(byte[] lengths) {
		Arrays.fill(this.lengthCounts, 0);
		int alphabet = lengths.length;
		int n = bits(2) + 1;
		int width = Integer.SIZE - Integer.numberOfLeadingZeros(alphabet - 1);
		int[] symbols = new int[n];
		for (int i = 0; i < n; i++) {
			symbols[i] = bits(width);
			if (symbols[i] >= alphabet) {
				throw broken();
			}
		}
		boolean steep = n == 4 && bits(1) == 1;
		for (int i = 0; i < n; i++) {
			if (lengths[symbols[i]] != 0) {
				throw broken();
			}
			int length = switch (n) {
				case 1, 2 -> 1;
				case 3 -> (i == 0) ? 1 : 2;
				default -> (steep) ? Math.min(i + 1, 3) : 2;
			};
			lengths[symbols[i]] = (byte) length;
			this.lengthCounts[length]++;
		}
	}

	private Code codeLengthCode(int skip) {
		byte[] own = new byte[18];
		Arrays.fill(this.lengthCounts, 0);
		int space = 32;
		int used = 0;
		for (int i = skip; i < 18 && space > 0; i++) {
			int prefix = peek() & 15;
			int length = LENGTH_VALUES[prefix];
			this.position += LENGTH_BITS[prefix];
			own[LENGTH_ORDER[i]] = (byte) length;
			if (length != 0) {
				this.lengthCounts[length]++;
				space -= 32 >> length;
				used++;
			}
		}
		if (used != 1 && space != 0) {
			throw broken();
		}
		return new Code(own, own.length, this.lengthCounts);
	}

	private int readLengths(byte[] lengths, int skip) {
		Code code = codeLengthCode(skip);
		Arrays.fill(this.lengthCounts, 0);
		int space = 32768;
		int before = 8;
		int repeat = 0;
		int repeated = 0;
		int i = 0;
		while (i < lengths.length && space > 0) {
			int symbol = symbol(code);
			if (symbol < 16) {
				repeat = 0;
				lengths[i++] = (byte) symbol;
				if (symbol != 0) {
					this.lengthCounts[symbol]++;
					before = symbol;
					space -= 32768 >> symbol;
				}
				continue;
			}
			int length = (symbol == 16) ? before : 0;
			int old = (length == repeated) ? repeat : 0;
			repeated = length;
			repeat = repeatCount(symbol, old);
			int more = repeat - old;
			space -= fillLengths(lengths, i, more, length);
			i += more;
		}
		if (space != 0) {
			throw broken();
		}
		return i;
	}

	// Return the number of slots occupied by this run in a 15-bit prefix code.
	private int fillLengths(byte[] lengths, int start, int count, int length) {
		if (count > lengths.length - start) {
			throw broken();
		}
		if (length == 0) {
			return 0;
		}
		this.lengthCounts[length] += count;
		Arrays.fill(lengths, start, start + count, (byte) length);
		return count << (15 - length);
	}

	// Consecutive repeat codes extend the previous run instead of starting a new one.
	private int repeatCount(int symbol, int previous) {
		int extra = symbol - 14;
		int base = (previous == 0) ? 0 : (previous - 2) << extra;
		return base + bits(extra) + 3;
	}

	/**
	 * Read a variable-length count.
	 * @return a count from 1 to 256
	 */
	private int count() {
		if (bits(1) == 0) {
			return 1;
		}
		int n = bits(3);
		return 1 + (1 << n) + bits(n);
	}


	/**
	 * Decode the prefix code selection for each block type and context.
	 * @param length number of context entries
	 * @param trees number of available prefix codes
	 * @return the code index for each entry
	 */
	private int[] contexts(int length, int trees) {
		int[] map = new int[length];
		if (trees < 2) {
			return map;
		}
		int longest = (bits(1) == 0) ? 0 : bits(4) + 1;
		Code code = code(trees + longest);
		int i = 0;
		while (i < length) {
			int symbol = symbol(code);
			if (symbol > longest) {
				map[i++] = symbol - longest;
			}
			else {
				int zeros = (symbol == 0) ? 1 : (1 << symbol) + bits(symbol);
				if (i + zeros > length) {
					throw broken();
				}
				i += zeros;
			}
		}
		if (bits(1) == 1) {
			inverseMoveToFront(map);
		}
		return map;
	}

	private static void inverseMoveToFront(int[] map) {
		int[] order = new int[256];
		for (int i = 0; i < order.length; i++) {
			order[i] = i;
		}
		for (int i = 0; i < map.length; i++) {
			int place = map[i];
			int value = order[place];
			map[i] = value;
			// Most symbols already sit at or near the front.
			for (int j = place; j > 0; j--) {
				order[j] = order[j - 1];
			}
			order[0] = value;
		}
	}

	private Code[] codes(int n, int alphabet) {
		Code[] codes = new Code[n];
		// Code retains only its lookup table. Reuse one length buffer for this alphabet.
		byte[] lengths = new byte[alphabet];
		for (int i = 0; i < n; i++) {
			if (i > 0) {
				Arrays.fill(lengths, (byte) 0);
			}
			codes[i] = code(lengths);
		}
		return codes;
	}

	// Resolve each context once per meta-block, outside the literal and distance loops.
	private static Code[] mapCodes(int[] map, Code[] codes) {
		Code[] result = new Code[map.length];
		for (int i = 0; i < map.length; i++) {
			result[i] = codes[map[i]];
		}
		return result;
	}

	private void run() {
		this.window = (1 << windowBits()) - 16;
		boolean last;
		do {
			last = bits(1) == 1;
			if (last && bits(1) == 1) {
				break;
			}
			readMetaBlock(last);
		}
		while (!last);
		alignToByte();
		if (this.size != this.out.length || this.position != ((long) this.end << 3)) {
			throw broken();
		}
	}

	private int windowBits() {
		if (bits(1) == 0) {
			return 16;
		}
		int prefix = bits(3);
		if (prefix != 0) {
			return 17 + prefix;
		}
		int suffix = bits(3);
		if (suffix == 1) {
			throw broken();
		}
		return (suffix == 0) ? 17 : 8 + suffix;
	}

	private void readMetaBlock(boolean last) {
		int nibbles = bits(2) + 4;
		if (nibbles == 7) {
			if (bits(1) != 0) {
				throw broken();
			}
			int bytes = bits(2);
			int skipped = (bytes == 0) ? 0 : readLength(bytes, 8, 1);
			takeAlignedBytes(skipped);
			return;
		}
		int length = readLength(nibbles, 4, 4);
		if (length > this.out.length - this.size) {
			throw broken();
		}
		if (!last && bits(1) == 1) {
			int start = takeAlignedBytes(length);
			System.arraycopy(this.in, start, this.out, this.size, length);
			this.size += length;
		}
		else {
			compressed(this.size + length);
		}
	}

	// RFC 7932 section 9.2 forbids a redundant high nibble (MLEN) or byte (MSKIPLEN).
	private int readLength(int units, int bitsPerUnit, int minimumUnits) {
		int encoded = bits(units * bitsPerUnit);
		if (units > minimumUnits && (encoded >>> ((units - 1) * bitsPerUnit)) == 0) {
			throw broken();
		}
		return encoded + 1;
	}

	private void compressed(int until) {
		Blocks literalBlocks = new Blocks();
		Blocks commandBlocks = new Blocks();
		Blocks distanceBlocks = new Blocks();
		int postfix = bits(2);
		int direct = bits(4) << postfix;
		int[] modes = new int[literalBlocks.types];
		for (int i = 0; i < modes.length; i++) {
			modes[i] = bits(2);
		}
		int literalTrees = count();
		int[] literalMap = contexts(64 * modes.length, literalTrees);
		int distanceTrees = count();
		int[] distanceMap = contexts(4 * distanceBlocks.types, distanceTrees);
		Code[] literals = mapCodes(literalMap, codes(literalTrees, 256));
		Code[] commands = codes(commandBlocks.types, 704);
		Code[] distances = mapCodes(distanceMap, codes(distanceTrees, 16 + direct + (48 << postfix)));
		while (this.size < until) {
			int command = symbol(commands[commandBlocks.nextType()]);
			int insert = INSERT_CELLS[command >> 6] + (command >> 3 & 7);
			int copy = COPY_CELLS[command >> 6] + (command & 7);
			int inserted = INSERT_BASE[insert] + bits(INSERT_BITS[insert]);
			int copied = COPY_BASE[copy] + bits(COPY_BITS[copy]);
			if (inserted > until - this.size) {
				throw broken();
			}
			insertLiterals(literalBlocks, modes, literals, inserted);
			if (this.size == until) {
				return;
			}
			int code = 0;
			if (command >= 128) {
				code = symbol(distances[4 * distanceBlocks.nextType() + Math.min(copied, 5) - 2]);
			}
			int distance = distance(code, postfix, direct);
			int farthest = Math.min(this.window, this.size);
			if (distance > farthest) {
				copyFromDictionary(copied, distance - farthest - 1, until);
			}
			else {
				if (code != 0) {
					this.newest = (this.newest + 1) & 3;
					this.recent[this.newest] = distance;
				}
				copyFromHistory(distance, copied, until);
			}
		}
	}

	private void insertLiterals(Blocks block, int[] modes, Code[] literals, int inserted) {
		while (inserted > 0) {
			// The context mode and prefix codes stay fixed up to the next block boundary.
			int count = block.take(inserted);
			inserted -= count;
			int mode = modes[block.type];
			int base = 64 * block.type;
			int p1 = (this.size > 0) ? this.out[this.size - 1] & 0xFF : 0;
			int p2 = (this.size > 1) ? this.out[this.size - 2] & 0xFF : 0;
			for (int i = 0; i < count; i++) {
				int literal = symbol(literals[base + context(mode, p1, p2)]);
				this.out[this.size++] = (byte) literal;
				p2 = p1;
				p1 = literal;
			}
		}
	}

	private static int context(int mode, int p1, int p2) {
		return switch (mode) {
			case 0 -> p1 & 0x3F;
			case 1 -> p1 >> 2;
			case 2 -> BrotliData.TEXT_CONTEXT.charAt(p1) | BrotliData.TEXT_CONTEXT.charAt(256 + p2);
			default -> (SIGNED_CONTEXT[p1] & 0xFF) << 3 | (SIGNED_CONTEXT[p2] & 0xFF);
		};
	}

	// RFC 7932 signed-byte contexts use eight nonuniform ranges.
	private static byte[] signedContext() {
		int[] limits = { 1, 16, 64, 128, 192, 240, 255, 256 };
		byte[] context = new byte[256];
		int start = 0;
		for (int group = 0; group < limits.length; group++) {
			Arrays.fill(context, start, limits[group], (byte) group);
			start = limits[group];
		}
		return context;
	}

	private void copyFromDictionary(int length, int number, int until) {
		word(length, number);
		if (this.size > until) {
			throw broken();
		}
	}

	private void copyFromHistory(int distance, int copied, int until) {
		if (copied > until - this.size) {
			throw broken();
		}
		// For overlapping matches, each copy doubles the available source bytes.
		int start = this.size - distance;
		while (copied > distance) {
			System.arraycopy(this.out, start, this.out, this.size, distance);
			this.size += distance;
			copied -= distance;
			distance *= 2;
		}
		System.arraycopy(this.out, start, this.out, this.size, copied);
		this.size += copied;
	}

	private int distance(int code, int postfix, int direct) {
		if (code < 16) {
			int distance = this.recent[this.newest - DISTANCE_INDEX[code] & 3] + RECENT_PLUS[code];
			if (distance <= 0) {
				throw broken();
			}
			return distance;
		}
		if (code < 16 + direct) {
			return code - 15;
		}
		int rest = code - 16 - direct;
		int high = rest >> postfix;
		int extra = 1 + (high >> 1);
		int offset = (2 + (high & 1) << extra) - 4;
		return (offset + bits(extra) << postfix) + (rest & (1 << postfix) - 1) + direct + 1;
	}

	/**
	 * Append a transformed word from the static dictionary.
	 * @param length length of the untransformed word
	 * @param number combined word and transformation index
	 */
	private void word(int length, int number) {
		if (length < 4 || length > 24) {
			throw broken();
		}
		int bits = WORD_BITS[length];
		int transform = number >> bits;
		if (transform >= BrotliData.transformCount()) {
			throw broken();
		}
		int from = (number & (1 << bits) - 1) * length;
		for (int i = 4; i < length; i++) {
			from += i << WORD_BITS[i];
		}
		int what = BrotliData.operation(transform);
		affix(BrotliData.prefix(transform));
		int start = this.size;
		int first = (what > 11) ? what - 11 : 0;
		int beyond = (what < 10) ? length - what : length;
		for (int i = first; i < beyond; i++) {
			put(WORDS[from + i] & 0xFF);
		}
		if (what == 10 || what == 11) {
			int i = start;
			do {
				i += upper(i);
			}
			while (what == 11 && i < this.size);
		}
		affix(BrotliData.suffix(transform));
	}

	private void affix(int number) {
		String affix = BrotliData.AFFIXES[number];
		for (int i = 0; i < affix.length(); i++) {
			put(affix.charAt(i));
		}
	}

	/**
	 * Apply the Brotli uppercase transform to one character.
	 * @param i position in the output
	 * @return the number of bytes occupied by the character
	 */
	private int upper(int i) {
		int b = this.out[i] & 0xFF;
		if (b < 0xC0) {
			if (b >= 'a' && b <= 'z') {
				this.out[i] ^= 32;
			}
			return 1;
		}
		int bytes = (b < 0xE0) ? 2 : 3;
		if (i + bytes <= this.size) {
			this.out[i + bytes - 1] ^= (byte) ((bytes == 2) ? 32 : 5);
		}
		return bytes;
	}


	/**
	 * Canonical prefix codes with a direct lookup for up to nine bits.
	 * Leaves store the symbol and its four-bit length. Negative entries store
	 * the negated offset and width of a secondary table in the same array.
	 */
	private static final class Code {

		private static final int ROOT_BITS = 9;

		final int mask;

		// At most 704 symbols, 512 root entries and one partially filled prefix
		// per suffix width (2 + 4 + ... + 64). Both symbols and offsets fit in
		// 11 bits, leaving four bits for the length and one for the sign.
		final short[] table;

		Code(byte[] lengths, int limit, int[] next) {
			// Convert the length counts to the first canonical code of each length.
			int max = 0;
			int used = 0;
			int code = 0;
			for (int length = 1; length < next.length; length++) {
				int count = next[length];
				if (count != 0) {
					max = length;
					used += count;
				}
				next[length] = code;
				code = (code + count) << 1;
			}
			if (used == 1) {
				// A single symbol consumes no bits.
				int symbol = 0;
				while (lengths[symbol] == 0) {
					symbol++;
				}
				this.mask = 0;
				this.table = new short[] { (short) (symbol << 4) };
				return;
			}
			int rootSize = 1 << Math.min(max, ROOT_BITS);
			this.mask = rootSize - 1;
			this.table = buildTable(next, max, rootSize);
			for (int symbol = 0; symbol < limit; symbol++) {
				int length = lengths[symbol];
				if (length != 0) {
					add(symbol, length, next[length]++);
				}
			}
		}

		// Codes are consecutive in canonical order. Starting at the longest ones
		// assigns each shared prefix exactly the number of suffix bits it needs.
		private static short[] buildTable(int[] next, int max, int rootSize) {
			short[] table = new short[tableSize(next, max, rootSize)];
			int prefix = rootSize;
			int offset = rootSize;
			for (int length = max; length > ROOT_BITS; length--) {
				int extra = length - ROOT_BITS;
				int start = next[length] >>> extra;
				while (prefix > start) {
					prefix--;
					int index = Integer.reverse(prefix) >>> (Integer.SIZE - ROOT_BITS);
					table[index] = (short) -((offset << 4) | extra);
					offset += 1 << extra;
				}
			}
			return table;
		}

		private static int tableSize(int[] next, int max, int rootSize) {
			int size = rootSize;
			int prefix = rootSize;
			for (int length = max; length > ROOT_BITS; length--) {
				int extra = length - ROOT_BITS;
				int start = next[length] >>> extra;
				size += (prefix - start) << extra;
				prefix = start;
			}
			return size;
		}

		private void add(int symbol, int length, int code) {
			// Brotli transmits prefix codes most significant bit first in a little-endian stream.
			int reversed = Integer.reverse(code) >>> (Integer.SIZE - length);
			int start = 0;
			int end = this.mask + 1;
			int step = 1 << length;
			if (length > ROOT_BITS) {
				int branch = -this.table[reversed & this.mask];
				start = branch >>> 4;
				end = start + (1 << (branch & 15));
				reversed >>>= ROOT_BITS;
				step >>>= ROOT_BITS;
			}
			for (int i = start + reversed; i < end; i += step) {
				this.table[i] = (short) ((symbol << 4) | length);
			}
		}

	}


	/**
	 * Literals, commands or distances come in blocks of several types, each with codes of
	 * its own.
	 */
	private final class Blocks {

		final int types = count();

		private final @Nullable Code typeCode;

		private final @Nullable Code countCode;

		int type;

		private int previous = 1;

		private int left = 1 << 28;

		Blocks() {
			this.typeCode = (this.types < 2) ? null : code(this.types + 2);
			this.countCode = (this.types < 2) ? null : code(26);
			if (this.types >= 2) {
				this.left = length();
			}
		}

		private int length() {
			if (this.countCode == null) {
				throw broken();
			}
			int symbol = symbol(this.countCode);
			return COUNT_BASE[symbol] + bits(COUNT_BITS[symbol]);
		}

		int nextType() {
			take(1);
			return this.type;
		}

		// Consume at most the remainder of the current block and expose its type.
		int take(int requested) {
			if (this.left == 0) {
				if (this.typeCode == null) {
					throw broken();
				}
				int symbol = symbol(this.typeCode);
				int following = symbol - 2;
				if (symbol == 0) {
					following = this.previous;
				}
				else if (symbol == 1) {
					following = (this.type + 1) % this.types;
				}
				this.previous = this.type;
				this.type = following;
				this.left = length();
			}
			int count = Math.min(requested, this.left);
			this.left -= count;
			return count;
		}

	}

}
