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

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Compare fluent styles with the coordinate map API on the same prepared fonts.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class StyleBuilderTests {

	private static final Path FIXTURES = Path.of("src/test/resources/fixtures");

	private static final Path OPEN_SANS = FIXTURES.resolve("instances/OpenSans-subset.ttf");

	private static final Path PAINTS = FIXTURES.resolve("font-engine/paints.ttf");


	/**
	 * Named weights have fixed coordinates regardless of the loaded font.
	 * @param weight conventional weight name
	 * @param value OpenType weight coordinate
	 */
	@ParameterizedTest
	@CsvSource({ "THIN,100", "EXTRA_LIGHT,200", "LIGHT,300", "REGULAR,400", "MEDIUM,500", "SEMI_BOLD,600",
			"BOLD,700", "EXTRA_BOLD,800", "BLACK,900" })
	void exposesConventionalWeights(FontWeight weight, int value) {
		assertThat(weight.getValue()).isEqualTo(value);
	}

	/** Both APIs support simultaneous weight and width settings, including fractional widths. */
	@Test
	void combinesWeightAndWidth() throws Exception {
		StaticFont font = StaticFont.prepare(OPEN_SANS);
		assertThat(font.getAxes()).containsOnlyKeys(AxisTags.WEIGHT, AxisTags.WIDTH);
		byte[] expected = font.instantiate(Map.of("wght", 700, "wdth", 87.5));
		assertThat(font.style().weight(FontWeight.BOLD).width(87.5).build()).isEqualTo(expected);
		assertThat(font.style().axis(AxisTags.WIDTH, 87.5).weight(700).build()).isEqualTo(expected);
	}

	/** Preserve intermediate weights when instantiating CFF2 outlines. */
	@Test
	void preservesFractionalWeights() throws Exception {
		StaticFont font = StaticFont.prepare(FIXTURES.resolve("font-engine/postscript-variable.otf"));
		assertThat(font.style().weight(567.25).build()).isEqualTo(font.instantiate(Map.of("wght", 567.25)));
	}

	/** A builder retains its own settings but never its last output or another builder's choices. */
	@Test
	void keepsBuildersAndResultsIndependent() throws Exception {
		StaticFont font = StaticFont.prepare(OPEN_SANS);
		StaticFont.StyleBuilder defaults = font.style();
		StaticFont.StyleBuilder style = font.style().weight(FontWeight.BOLD).width(75);
		byte[] bold = style.build();
		assertThat(bold).isEqualTo(font.instantiate(Map.of(AxisTags.WEIGHT, 700, AxisTags.WIDTH, 75)));
		assertThat(style.build()).isNotSameAs(bold).isEqualTo(bold);
		style.axis(AxisTags.WEIGHT, 500).width(100);
		assertThat(style.build()).isEqualTo(font.instantiate(Map.of(AxisTags.WEIGHT, 500, AxisTags.WIDTH, 100)));
		assertThat(defaults.build()).isEqualTo(font.instantiate(Map.of()));
	}

	/** Figtree has different horizontal advances for the two policies. */
	@Test
	void selectsHorizontalAdvancesPerBuilder() throws Exception {
		StaticFont font = StaticFont.prepare(FIXTURES.resolve("figtree/Figtree-Variable.woff2"));
		// Figtree defaults to 300, so an empty builder must not assume regular (400).
		assertThat(font.style().build()).isEqualTo(font.instantiate(Map.of()));
		var axes = Map.of(AxisTags.WEIGHT, 700);
		StaticFont.StyleBuilder style = font.style().weight(FontWeight.BOLD).advances(StaticFont.Advances.HVAR);
		assertThat(style.build()).isEqualTo(font.instantiate(axes, StaticFont.Advances.HVAR));
		assertThat(font.style().weight(700).build()).isEqualTo(font.instantiate(axes));
		assertThat(style.advances(StaticFont.Advances.STATIC).build()).isEqualTo(font.instantiate(axes));
	}

	/** Preserve the case of custom axis tags used by variable color glyphs. */
	@Test
	void supportsCustomAxes() throws Exception {
		StaticFont font = StaticFont.prepare(PAINTS);
		assertThat(font.style().axis("ROTA", 130).axis("CLXI", 50).build())
			.isEqualTo(font.instantiate(Map.of("ROTA", 130, "CLXI", 50)));
		StaticFont.StyleBuilder unknown = font.style().axis("rota", 130);
		assertThatIllegalArgumentException().isThrownBy(unknown::build).withMessage("Unknown axis rota");
	}

	/** Verify the coordinates for the three standard axes absent from the bundled fonts. */
	@Test
	void mapsSlantOpticalSizeAndItalic() throws Exception {
		StaticFont font = prepareRetaggedAxes();
		StaticFont.StyleBuilder style = font.style().slant(-12).opticalSize(14).italic(true);
		assertThat(style.build()).isEqualTo(font.instantiate(Map.of("slnt", -12, "opsz", 14, "ital", 1)));
		assertThat(style.italic(false).build()).isEqualTo(font.instantiate(Map.of("slnt", -12, "opsz", 14, "ital", 0)));
	}

	/** Reject unsupported axes and invalid final values at build time. */
	@Test
	void validatesTheFinalCoordinates() throws Exception {
		StaticFont font = StaticFont.prepare(OPEN_SANS);
		StaticFont.StyleBuilder italic = font.style().italic(true);
		assertThatIllegalArgumentException().isThrownBy(italic::build).withMessage("Unknown axis ital");
		StaticFont.StyleBuilder heavy = font.style().weight(FontWeight.BLACK);
		assertThatIllegalArgumentException().isThrownBy(heavy::build).withMessage("Invalid value for wght");
		assertThat(heavy.weight(800).build()).isEqualTo(font.instantiate(Map.of(AxisTags.WEIGHT, 800)));
		for (double invalid : new double[] { 74.99, 101, Double.NaN, Double.POSITIVE_INFINITY }) {
			StaticFont.StyleBuilder width = font.style().width(invalid);
			assertThatIllegalArgumentException().isThrownBy(width::build).withMessage("Invalid value for wdth");
		}
	}

	/**
	 * Relabel three custom coordinates in memory, keeping their original ranges and delta data.
	 * @return a font for comparing fluent and explicit coordinates
	 * @throws IOException if the fixture cannot be read
	 */
	private static StaticFont prepareRetaggedAxes() throws IOException {
		byte[] source = Files.readAllBytes(PAINTS);
		Bytes bytes = new Bytes(source);
		for (int i = 0; i < bytes.u16(4); i++) {
			int entry = 12 + i * 16;
			if (bytes.tag(entry).equals("fvar")) {
				int table = bytes.u32(entry + 8);
				int first = table + bytes.u16(table + 4);
				int size = bytes.u16(table + 10);
				ByteBuffer data = ByteBuffer.wrap(source);
				data.put(first, AxisTags.SLANT.getBytes(StandardCharsets.US_ASCII));
				data.put(first + size, AxisTags.OPTICAL_SIZE.getBytes(StandardCharsets.US_ASCII));
				data.put(first + 2 * size, AxisTags.ITALIC.getBytes(StandardCharsets.US_ASCII));
				return StaticFont.prepare(source);
			}
		}
		throw new AssertionError("Missing axes in color font");
	}

}
