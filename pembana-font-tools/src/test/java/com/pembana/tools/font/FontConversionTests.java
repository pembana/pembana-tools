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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verify static metrics, color and outline tables against independent font fixtures.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class FontConversionTests {

	/** Directory of sample fonts covering different outline and color formats. */
	private static final Path FIXTURES = Path.of("src/test/resources/fixtures/font-engine");


	/** Preserve fractional design coordinates when converting CFF2 to CFF1. */
	@Test
	void exportsStaticPostScriptOutlines() throws Exception {
		byte[] data = Files.readAllBytes(FIXTURES.resolve("postscript-variable.otf"));
		StaticFont font = StaticFont.prepare(data);
		assertThat(font.getOutputFormat()).isEqualTo(StaticFont.OutputFormat.OPEN_TYPE_CFF);
		for (var entry : Map.of(200.0, 624, 567.25, 669, 700.0, 690).entrySet()) {
			var axes = Map.of("wght", entry.getKey());
			byte[] result = font.instantiate(axes);
			assertThat(result).isEqualTo(StaticFont.instantiate(data, axes));
			Tables face = new Tables(result);
			assertThat(face.need("CFF ").u8(0)).isOne();
			assertThat(face.has("CFF2")).isFalse();
			assertThat(face.has("fvar")).isFalse();
			assertThat(face.need("maxp").u16(4)).isEqualTo(289);
			assertThat(face.need("hmtx").u16(0)).isEqualTo(entry.getValue());
			assertThat(face.need("OS/2").u16(4)).isEqualTo(entry.getKey().intValue());
		}
	}

	/** Recompute the advance and side bearing for the first letter in Brygada 1918. */
	@Test
	void appliesIntermediateTrueTypeWeight() throws Exception {
		StaticFont font = StaticFont.prepare(Files.readAllBytes(FIXTURES.resolve("variable.woff2")));
		Tables standard = new Tables(font.instantiate(Map.of()));
		Tables medium = new Tables(font.instantiate(Map.of("wght", 537)));
		assertThat(standard.need("hmtx").u16(4)).isEqualTo(700);
		assertThat(standard.need("hmtx").i16(6)).isEqualTo(-17);
		assertThat(medium.need("hmtx").u16(4)).isEqualTo(697);
		assertThat(medium.need("hmtx").i16(6)).isEqualTo(-26);
		assertThat(medium.need("maxp").u16(4)).isEqualTo(268);
		assertThat(medium.has("gvar")).isFalse();
	}

	/** Resolve COLR v1 paints and clip boxes while leaving the palette unchanged. */
	@Test
	void freezesColorPaintsAndClipping() throws Exception {
		byte[] data = Files.readAllBytes(FIXTURES.resolve("paints.ttf"));
		StaticFont font = StaticFont.prepare(data);
		Tables original = new Tables(data);
		Tables standard = new Tables(font.instantiate(Map.of()));
		Tables varied = new Tables(font.instantiate(Map.of("ROTA", 130, "GRX0", -10, "GRR0", 123,
				"CLXI", 50, "COL2", 0.25, "TRXX", 0.125)));
		assertThat(varied.copy("CPAL")).isEqualTo(original.copy("CPAL"));
		assertThat(original.need("COLR").u32(30)).isPositive();
		Bytes color = varied.need("COLR");
		assertThat(color.u16(0)).isOne();
		assertThat(color.u32(26)).isZero();
		assertThat(color.u32(30)).isZero();
		// U+F0C04 has glyph ID 15 and uses the CLXI axis for its left clip edge.
		assertThat(clipLeft(standard.need("COLR"), 15)).isEqualTo(250);
		assertThat(clipLeft(color, 15)).isEqualTo(300);
	}

	/**
	 * Locate the rectangle that clips a color glyph and check that it no longer depends on
	 * variable settings.
	 * @param color exported color table
	 * @param glyph glyph index to find
	 * @return horizontal position of the rectangle's left edge
	 */
	private static int clipLeft(Bytes color, int glyph) {
		Bytes clips = color.requiredRef32(22);
		for (int i = 0; i < clips.u32(1); i++) {
			int clipOffset = 5 + 7 * i;
			if (glyph >= clips.u16(clipOffset) && glyph <= clips.u16(clipOffset + 2)) {
				Bytes box = clips.from(clips.u24(clipOffset + 4));
				assertThat(box.u8(0)).isOne();
				return box.i16(1);
			}
		}
		throw new AssertionError("Missing clip box for glyph " + glyph);
	}

}
