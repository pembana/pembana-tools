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
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Check synthetic CFF2 charstrings with two independent font dictionaries.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class Cff2Tests {

	/**
	 * Pack numeric instruction codes into a small test program.
	 * @param values numbers whose low bytes form the program
	 * @return the bytes in the supplied order
	 */
	private static byte[] data(int... values) {
		byte[] result = new byte[values.length];
		for (int i = 0; i < values.length; i++) {
			result[i] = (byte) values[i];
		}
		return result;
	}

	/**
	 * Write a small CFF2 list with one-byte offsets for the test font.
	 * @param out buffer receiving the list
	 * @param entries records to include
	 */
	private static void index(ByteBuffer out, byte[]... entries) {
		out.putInt(entries.length);
		if (entries.length == 0) {
			return;
		}
		out.put((byte) 1);
		int off = 1;
		for (byte[] entry : entries) {
			out.put((byte) off);
			off += entry.length;
		}
		out.put((byte) off);
		for (byte[] entry : entries) {
			out.put(entry);
		}
	}

	/**
	 * One global subroutine calls local subroutine zero, whose program differs by
	 * dictionary.
	 */
	private static byte[] fixture(int format, byte[] first, byte[] global) {
		var out = ByteBuffer.allocate(1024);
		out.put(data(2, 0, 5, 0, 29));
		out.put(data(248, 149, 25)); // Legacy maxstack 513
		out.put((byte) 29).putInt(0).put((byte) 17);
		out.put((byte) 29).putInt(0).putShort((short) 0x0c24);
		out.put((byte) 29).putInt(0).putShort((short) 0x0c25);
		out.put((byte) 29).putInt(0).put((byte) 24);
		index(out, global);
		out.putInt(9, out.position());
		index(out, first, data(32, 29), data(32, 29), data(139, 15, 32, 29));

		int a = out.position();
		// vsindex 0, variable StdHW = 60 + 5 * 0.5, BlueValues = [-8, 2]
		out.put(data(139, 22, 199, 144, 140, 23, 10, 129, 149, 143, 143, 141, 23, 6, 155, 19));
		index(out, data(149, 159, 140, 16, 22, 239, 139, 39, 139, 5));
		int b = out.position();
		// vsindex 1 selects the inactive negative region for the same StdHW blend
		out.put(data(140, 22, 199, 144, 140, 23, 10, 148, 19));
		index(out, data(159, 179, 140, 16, 22, 239, 239, 39, 39, 5));
		out.putInt(15, out.position());
		index(out, data(155, 28, a >> 8, a, 18), data(148, 28, b >> 8, b, 18));

		out.putInt(22, out.position());
		switch (format) {
			case 0 -> out.put(data(0, 0, 0, 1, 1));
			case 3 -> out.put(data(3, 0, 2, 0, 0, 0, 0, 2, 1, 0, 4));
			case 4 -> out.put(data(4, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2, 0, 1, 0, 0, 0, 4));
			default -> throw new IllegalArgumentException();
		}

		// Two variation regions, one for each side of zero
		out.putInt(29, out.position());
		out.putShort((short) 48);
		out.putShort((short) 1).putInt(16).putShort((short) 2).putInt(32).putInt(40);
		out.put(data(0, 1, 0, 2, 0, 0, 64, 0, 64, 0, 192, 0, 192, 0, 0, 0));
		out.put(data(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1));
		return Arrays.copyOf(out.array(), out.position());
	}

	/**
	 * Convert a four-glyph test font halfway along its positive axis.
	 * @param format format of the glyph-to-dictionary mapping
	 * @param first drawing instructions for the first glyph
	 * @param global shared drawing routine
	 * @return the static CFF table and measured glyph bounds
	 */
	private static StaticCffUtils.Result freeze(int format, byte[] first, byte[] global) {
		return StaticCffUtils.freeze(new Bytes(fixture(format, first, global)), new double[] { 0.5 }, 2048,
				new int[] { 0, 512, 1024, 65535 }, "Synthetic");
	}

	/**
	 * Check that conversion rejects a malformed drawing program.
	 * @param first first glyph's instructions
	 * @param global shared routine available to the glyph
	 */
	private static void reject(byte[] first, byte[] global) {
		assertThatIllegalArgumentException().isThrownBy(() -> freeze(0, first, global));
	}

	/**
	 * Check that a particular sequence of instructions survives conversion intact.
	 * @param cff exported outline table
	 * @param sequence consecutive bytes expected in the table
	 */
	private static void contains(byte[] cff, byte[] sequence) {
		assertThat(cff).containsSequence(sequence);
	}

	/**
	 * Test an interpolated horizontal stem, a vertical stem, two masks and all flex
	 * controls.
	 */
	static byte[] hintedGlyph() {
		return data(139, 159, 149, 140, 16, 18, 149, 169, 23, 20, 192, 19, 192, 139, 139, 21, 149, 149, 144, 149, 149,
				149, 149, 12, 34, 19, 128, 149, 139, 149, 144, 149, 139, 149, 139, 149, 134, 149, 139, 189, 12, 35, 149,
				139, 149, 144, 149, 149, 149, 134, 149, 12, 36, 149, 139, 149, 144, 149, 139, 149, 139, 149, 134, 149,
				12, 37);
	}

	/** Reject empty, oversized and delimited names before writing the CFF Name INDEX. */
	@Test
	void rejectsInvalidPostScriptNames() {
		var cff = new Bytes(fixture(0, hintedGlyph(), data(32, 10)));
		double[] coordinates = { 0.5 };
		int[] advances = { 0, 512, 1024, 65535 };
		for (String name : new String[] { "", "a".repeat(128), "Not Valid", "A/B", "Face[1]", "É" }) {
			assertThatIllegalArgumentException()
				.isThrownBy(() -> StaticCffUtils.freeze(cff, coordinates, 2048, advances, name))
				.withMessage("Invalid CFF PostScript name");
		}
	}

	/** Compare equivalent CFF exports by their encoded data and glyph bounds. */
	@Test
	void comparesEncodedGlyphsAndBounds() {
		var result = freeze(0, hintedGlyph(), data(32, 10));
		var copy = new StaticCffUtils.Result(result.cff().clone(), result.bounds().clone());
		assertThat(result).isEqualTo(copy)
			.hasSameHashCodeAs(copy)
			.isNotEqualTo(new StaticCffUtils.Result(new byte[0], copy.bounds()))
			.isNotEqualTo(new StaticCffUtils.Result(copy.cff(), new StaticMetrics.Bounds[0]));
		assertThat(result.toString()).contains(result.cff().length + " bytes", result.bounds().length + " glyphs");
	}

	/**
	 * Verify cubic extrema, blend and vsindex, and hint preservation in glyphs and
	 * subroutines.
	 */
	@Test
	void cubicBoundsAndHinting() {
		byte[] normal = data(32, 10);
		byte[] previous = null;
		for (int format : new int[] { 0, 3, 4 }) {
			var result = freeze(format, data(139, 139, 21, 139, 239, 239, 139, 139, 39, 8), normal);
			var bounds = result.bounds();
			assertThat(bounds[0]).isEqualTo(new StaticMetrics.Bounds(0, 0, 100, 75, false));
			assertThat(bounds[1].left()).isEqualTo(20);
			assertThat(bounds[2].left()).isEqualTo(20);
			assertThat(bounds[3].left()).isEqualTo(40);
			if (previous != null) {
				assertThat(result.cff()).as("Equivalent FDSelect encodings").containsExactly(previous);
			}
			previous = result.cff();
		}

		var hinted = freeze(0, hintedGlyph(), data(139, 159, 1, 149, 169, 3, 32, 10));
		assertThat(hinted.bounds()[0].right()).isEqualTo(240);
		contains(hinted.cff(), data(139, 164, 18, 149, 169, 23, 20, 192, 19, 192));
		contains(hinted.cff(), data(139, 159, 1, 149, 169, 3));
		contains(hinted.cff(), data(12, 34, 19, 128));
		for (int op = 35; op <= 37; op++) {
			contains(hinted.cff(), data(12, op));
		}
		contains(hinted.cff(), data(29, 0, 0, 0, 63, 10)); // Rounded StdHW 63
		contains(hinted.cff(), data(29, 0, 0, 0, 60, 10)); // StdHW 60
		contains(hinted.cff(), data(29, 255, 255, 255, 248, 29, 0, 0, 0, 10, 6)); // [-8, 2]
	}

	/** Reject incomplete instructions, invalid subroutines and excessive operands. */
	@Test
	void malformedCharstrings() {
		byte[] normal = data(32, 10);
		var excessive = new byte[49];
		Arrays.fill(excessive, (byte) 139);
		excessive[48] = 1;
		reject(excessive, normal);
		reject(data(139, 159, 18, 19), normal); // Truncated mask
		reject(data(139, 139, 21, 12, 34), normal); // Missing flex operands

		for (byte[] op : new byte[][] { data(32, 10, 10), data(16), data(139, 139, 21, 239, 5),
				data(139, 139, 21, 139, 139, 8), data(12, 38), data(139) }) {
			reject(op, normal);
		}

	}

}
