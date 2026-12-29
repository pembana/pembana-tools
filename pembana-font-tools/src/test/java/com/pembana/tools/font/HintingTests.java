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
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verify control value interpolation and specialized TrueType instructions.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class HintingTests {

	/**
	 * Turn human-readable groups of hexadecimal digits into test bytes.
	 * @param s hexadecimal text with optional spaces
	 * @return the encoded bytes
	 */
	private static byte[] hex(String s) {
		return HexFormat.of().parseHex(s.replace(" ", ""));
	}

	/**
	 * Start a one-glyph font with just enough header data to test pixel alignment instructions.
	 * @return a writable set of tables containing the initial {@code maxp} record
	 */
	private static Map<String, byte[]> font() {
		var map = new TreeMap<String, byte[]>();
		var maxp = ByteBuffer.allocate(32);
		maxp.putInt(0x10000).putShort((short) 1).putShort(24, (short) 2);
		map.put("maxp", maxp.array());
		return map;
	}

	/**
	 * Assemble the test tables into a font and resolve the instructions for fitting its
	 * outlines to a pixel grid.
	 * @param input tables for the test font
	 * @param at normalized axis settings
	 * @return updated instruction and size tables
	 */
	private static Map<String, byte[]> freeze(Map<String, byte[]> input, double... at) {
		int start = 12 + input.size() * 16;
		int size = start + input.values().stream().mapToInt((a) -> a.length).sum();
		var sfnt = ByteBuffer.allocate(size).putInt(0x10000).putShort((short) input.size());
		sfnt.position(12);
		for (var e : input.entrySet()) {
			byte[] data = e.getValue();
			sfnt.put(e.getKey().getBytes(StandardCharsets.US_ASCII)).putInt(0).putInt(start).putInt(data.length);
			sfnt.put(start, data);
			start += data.length;
		}
		var out = new TreeMap<String, byte[]>();
		out.put("maxp", requiredTable(input, "maxp").clone());
		StaticHintingUtils.freeze(new Tables(sfnt.array()), at, out);
		return out;
	}

	/**
	 * Find a test table and fail with its name if the setup omitted it.
	 * @param tables available tables
	 * @param tag four-character table name
	 * @return the required table bytes
	 */
	private static byte[] requiredTable(Map<String, byte[]> tables, String tag) {
		byte[] table = tables.get(tag);
		if (table == null) {
			throw new IllegalStateException("Missing test table " + tag);
		}
		return table;
	}

	/**
	 * Compare the output byte for byte with a readable hexadecimal sequence.
	 * @param actual bytes produced by the conversion
	 * @param expected expected bytes in hexadecimal
	 */
	private static void expect(byte[] actual, String expected) {
		assertThat(actual).containsExactly(hex(expected));
	}

	/**
	 * Check that malformed hint data is rejected at the positive end of the axis.
	 * @param input test font with the invalid data
	 */
	private static void invalid(Map<String, byte[]> input) {
		assertThatIllegalArgumentException().isThrownBy(() -> freeze(input, 1));
	}

	/** Apply sparse and shared tuples to the control value table. */
	@Test
	void controlDeltas() {
		var src = font();
		src.put("cvt ", hex("0000 0000 0000 0000"));
		src.put("cvar", hex("00010000 8003 001e" + " 0004 8000 4000" + " 0004 c000 2000 0000 4000" + " 0006 a000 4000" +
				" 03 02 01 00 02" + " 02 01 01 fe" + " 40 fed4 81" + " 00 03 ff 00 ff ff"));
		// Two tuples share repeated CVT indices [1,1,3]. The last uses all four entries.
		expect(requiredTable(freeze(src, .25), "cvt "), "0000 ff6b 0000 ffff");
		expect(requiredTable(freeze(src, .5), "cvt "), "0000 fed5 0000 ffff");
		expect(requiredTable(freeze(src, 0), "cvt "), "0000 0000 0000 0000");
		expect(requiredTable(src, "cvt "), "0000 0000 0000 0000");
		src.put("cvt ", hex("7fff"));
		src.put("cvar", hex("00010000 0001 000e 0003 a000 4000 00 00 01"));
		invalid(src);
		src.put("cvt ", hex("00"));
		invalid(src);
		src.put("cvt ", hex("0000"));
		src.put("cvar", hex("00010000 0001 000e 0005 a000 4000 01 00 01 00 01"));
		invalid(src);
		src.put("cvar", hex("00010000 0001 000e 0001 a000 4000 00 00 01"));
		invalid(src);
		src.put("cvar", hex("00010000 0001 000e 0003 2000 4000 00 00 01"));
		invalid(src);
		src.put("cvar", hex("00020000"));
		invalid(src);
	}

	/**
	 * Add a glyph whose program reads the variation settings so the test can find that
	 * instruction in either glyph format.
	 * @param input tables to extend
	 * @param composite whether to use a composite glyph instead of a simple one
	 */
	private static void glyph(Map<String, byte[]> input, boolean composite) {
		input.put("head", new byte[54]);
		ByteBuffer.wrap(requiredTable(input, "maxp")).putShort(26, (short) 4);
		String header = composite ? "ffff 0000000000000000 0102 0000 0000" : "0000 0000000000000000";
		byte[] glyph = hex(header + " 0004 91 21 21 00");
		input.put("glyf", glyph);
		input.put("loca", ByteBuffer.allocate(4).putShort(2, (short) (glyph.length / 2)).array());
	}

	/**
	 * Keep literal instructions and the interpreter limits of the specialized program.
	 */
	@Test
	void variationProgram() {
		var src = font();
		String literals = "b0 91 b8 0091 40 02 9191 41 01 0091";
		src.put("prep", hex(literals));
		expect(requiredTable(freeze(src, .5, -1), "prep"), literals);
		src.put("prep", hex("41 01 00"));
		invalid(src);
		src.put("fpgm", hex("b0 91 89 41 02 0000 0000 2d"));
		ByteBuffer.wrap(requiredTable(src, "maxp")).putShort(22, (short) 1);
		src.put("prep", hex("00"));
		expect(requiredTable(freeze(src, .5, -1), "prep"), "00");
		for (boolean composite : new boolean[] { false, true }) {
			glyph(src, composite);
			var out = freeze(src, .5, -1);
			expect(requiredTable(out, "prep"), "00 b0 91 89 41 02 2000 c000 2d");
			expect(requiredTable(out, "fpgm"), "b0 91 89 41 02 0000 0000 2d");
			var maxp = new Bytes(requiredTable(out, "maxp"));
			assertThat(maxp.u16(22)).isEqualTo(2);
			assertThat(maxp.u16(24)).isEqualTo(3);
			assertThat(maxp.u16(26)).isEqualTo(4);
		}
		src = font();
		src.put("fpgm", hex("b0 00 2c 91 2d"));
		expect(requiredTable(freeze(src, -.125), "prep"), "b0 91 89 41 01 f800 2d");
		var wide = freeze(src, new double[256]);
		byte[] code = requiredTable(wide, "prep");
		assertThat(code).hasSize(520);
		assertThat(code[4]).isEqualTo((byte) -1);
		assertThat(code[515]).isEqualTo((byte) 0x41);
		assertThat(code[516]).isEqualTo((byte) 1);
		ByteBuffer.wrap(requiredTable(src, "maxp")).putShort(24, (short) -1);
		invalid(src);
	}

}
