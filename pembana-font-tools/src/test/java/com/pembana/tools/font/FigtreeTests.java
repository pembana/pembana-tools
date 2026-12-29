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

import java.awt.Font;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Check original Figtree widths, hint flags, determinism and Java2D loading.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class FigtreeTests {

	/** Verify the bundled upright and italic WOFF2 assets. */
	@Test
	void embeddedStyles() throws Exception {
		Path dir = Path.of(System.getProperty("figtree.dir", "src/test/resources/fixtures/figtree"));
		for (String file : new String[] { "Figtree-Variable.woff2", "Figtree-Italic-Variable.woff2" }) {
			byte[] source = Files.readAllBytes(dir.resolve(file));
			byte[] original = source.clone();
			var prepared = StaticFont.prepare(source);
			String last = "";
			for (int weight : new int[] { 400, 537, 700 }) {
				Map<String, Float> axes = Map.of("wght", (float) weight);
				byte[] result = StaticTrueType.instantiate(source, axes);
				require(Arrays.equals(result, StaticTrueType.instantiate(source, axes)), "Nondeterministic conversion");
				require(Arrays.equals(source, original), "Input mutated");
				require(Arrays.equals(result, prepared.instantiate(axes)), "Prepared output mismatch");
				checkTables(result, weight);
				Font font = Font.createFont(Font.TRUETYPE_FONT, new ByteArrayInputStream(result));
				require(!last.equals(font.getPSName()), "Duplicate style name");
				last = font.getPSName();
				require(font.canDisplayUpTo("Pembana AV Ú Ā") == -1, "Missing sample character");
				if (!font.isItalic() && !last.contains("Italic") && (weight == 400 || weight == 700)) {
					int glyph = font.createGlyphVector(new java.awt.font.FontRenderContext(null, true, true), "Ú")
						.getGlyphCode(0);
					require(advance(result, glyph) == 709, "Uacute static width");
					byte[] layout = StaticFont.instantiate(source, axes, StaticFont.Advances.HVAR);
					require(Arrays.equals(layout, prepared.instantiate(axes, StaticFont.Advances.HVAR)),
							"Prepared HVAR mismatch");
					require(advance(layout, glyph) == ((weight == 400) ? 707 : 704), "Uacute HVAR width");
				}

			}
			for (Map<String, Float> invalid : java.util.List.of(Map.of("xxxx", 1f), Map.of("wght", 1000f),
					Map.of("wght", Float.NaN), Map.of("wght", Float.POSITIVE_INFINITY))) {
				assertThatIllegalArgumentException().isThrownBy(() -> StaticTrueType.instantiate(source, invalid));
			}
		}
	}

	/**
	 * Read the distance to the next glyph directly from the exported file. The two width
	 * policies intentionally give different results for upright Figtree.
	 * @param data exported font contents
	 * @param glyph glyph index
	 * @return horizontal advance in font units
	 */
	private static int advance(byte[] data, int glyph) {
		ByteBuffer b = ByteBuffer.wrap(data);
		for (int n = 0; n < Short.toUnsignedInt(b.getShort(4)); n++) {
			int p = 12 + 16 * n;
			// The exported hmtx table has a full metric for every glyph.
			if (b.getInt(p) == 0x686d7478) {
				return Short.toUnsignedInt(b.getShort(b.getInt(p + 8) + glyph * 4));
			}
		}
		throw new IllegalStateException("Missing horizontal metrics");
	}

	/**
	 * Check the file checksum, requested weight and overlap flags, and make sure the static
	 * font no longer contains variable tables.
	 * @param data exported font contents
	 * @param weight expected weight class
	 */
	private static void checkTables(byte[] data, int weight) {
		ByteBuffer b = ByteBuffer.wrap(data);
		int sum = 0;
		while (b.hasRemaining()) {
			sum += b.getInt();
		}
		require(sum == 0xB1B0AFBA, "Invalid SFNT checksum");
		int loca = 0;
		int glyf = 0;
		int count = 0;
		boolean found = false;
		for (int n = 0; n < Short.toUnsignedInt(b.getShort(4)); n++) {
			int p = 12 + 16 * n;
			String tag = new String(data, p, 4, java.nio.charset.StandardCharsets.US_ASCII);
			require(!Set.of("fvar", "gvar", "HVAR", "MVAR", "avar").contains(tag), "Variable table " + tag);
			if ("loca".equals(tag)) {
				loca = b.getInt(p + 8);
			}
			if ("glyf".equals(tag)) {
				glyf = b.getInt(p + 8);
			}
			if ("maxp".equals(tag)) {
				count = Short.toUnsignedInt(b.getShort(b.getInt(p + 8) + 4));
			}
			if ("OS/2".equals(tag)) {
				found = true;
				require(b.getShort(b.getInt(p + 8) + 4) == weight, "Weight mismatch");
			}
		}
		require(found, "Missing OS/2 table");
		require(loca > 0 && glyf > 0 && count > 0, "Missing glyph data");
		for (int glyph = 0; glyph < count; glyph++) {
			int p = loca + 4 * glyph;
			if (b.getInt(p) == b.getInt(p + 4)) {
				continue;
			}
			int start = glyf + b.getInt(p);
			int contours = b.getShort(start);
			if (contours < 0) {
				require((b.getShort(start + 10) & 0x400) != 0, "Missing composite overlap flag");
			}
			if (contours > 0) {
				int instructions = start + 10 + 2 * contours;
				int first = instructions + 2 + Short.toUnsignedInt(b.getShort(instructions));
				require((b.get(first) & 0x40) != 0, "Missing simple overlap flag");
			}
		}
	}

	/**
	 * Identify which property of the exported Figtree font failed a check.
	 * @param ok whether the property holds
	 * @param message description shown on failure
	 */
	private static void require(boolean ok, String message) {
		assertThat(ok).as(message).isTrue();
	}

}
