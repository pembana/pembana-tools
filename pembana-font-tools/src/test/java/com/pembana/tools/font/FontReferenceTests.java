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
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Compare exported fonts with independent FontTools measurements in design units.
 * Java 2D reads the actual character mappings and outlines without rasterizing text.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class FontReferenceTests {

	private static final Path FIXTURES = Path.of("src/test/resources/fixtures");

	private static final FontRenderContext CONTEXT = new FontRenderContext(null, true, true);


	/**
	 * Group the generated rows so each location needs only one export per width policy.
	 * @return source, policy and expected glyphs for each conversion
	 * @throws IOException if the reference data is missing or unreadable
	 */
	private static Stream<Arguments> instances() throws IOException {
		Map<Instance, List<Glyph>> references = new LinkedHashMap<>();
		List<String> rows = Files.readAllLines(FIXTURES.resolve("instances/glyphs.csv"));
		for (String row : rows.subList(1, rows.size())) {
			String[] fields = row.split(",");
			Instance instance = new Instance(fields[0], fields[1], Integer.parseInt(fields[2]));
			references.computeIfAbsent(instance, (key) -> new ArrayList<>()).add(Glyph.parse(fields));
		}
		return references.entrySet().stream().flatMap((entry) -> Stream.of(StaticFont.Advances.values())
			.map((policy) -> Arguments.of(entry.getKey(), policy, entry.getValue())));
	}

	/**
	 * Read the exported font at one em in design units to avoid scaling its outlines.
	 * @param instance source and design coordinates
	 * @param policy selection of advance widths
	 * @param glyphs FontTools measurements for the selected location
	 */
	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("instances")
	void matchesFontTools(Instance instance, StaticFont.Advances policy, List<Glyph> glyphs) throws Exception {
		StaticFont source = StaticFont.prepare(FIXTURES.resolve(instance.source));
		byte[] output = source.instantiate(instance.axes(), policy);
		Tables tables = new Tables(output);
		assertThat(tables.has("fvar")).as("Variable axes left in %s", instance).isFalse();
		assertThat(tables.need("head").u16(18)).as("Units per em for %s", instance).isEqualTo(instance.unitsPerEm);
		Metrics metrics = new Metrics(tables.need("hhea"), tables.need("hmtx"), tables.need("maxp").u16(4));
		Font font = Font.createFont(Font.TRUETYPE_FONT, new ByteArrayInputStream(output))
			.deriveFont((float) instance.unitsPerEm);
		// Java 2D can round fractional CFF coordinates to the adjacent design unit.
		var tolerance = within((source.getOutputFormat() == StaticFont.OutputFormat.OPEN_TYPE_CFF) ? 1.0 : 0.0);
		for (Glyph expected : glyphs) {
			String label = "%s %s U+%04X (gid %d)".formatted(instance, policy, expected.codePoint, expected.id);
			GlyphVector vector = font.createGlyphVector(CONTEXT, Character.toString(expected.codePoint));
			assertThat(vector.getGlyphCode(0)).as("%s glyph mapping", label).isEqualTo(expected.id);
			int expectedAdvance = (policy == StaticFont.Advances.HVAR) ? expected.hvarAdvance : expected.advance;
			int advance = metrics.advance(expected.id);
			int left = metrics.leftBearing(expected.id);
			assertThat(advance).as("%s advance", label).isEqualTo(expectedAdvance);
			assertThat(left).as("%s left side bearing", label).isEqualTo(expected.lsb);
			Rectangle2D box = vector.getGlyphOutline(0).getBounds2D();
			// Java 2D's y axis points down. OpenType's y axis points up.
			assertThat(box.getMinX()).as("%s xMin", label).isCloseTo(expected.xMin, tolerance);
			assertThat(-box.getMaxY()).as("%s yMin", label).isCloseTo(expected.yMin, tolerance);
			assertThat(box.getMaxX()).as("%s xMax", label).isCloseTo(expected.xMax, tolerance);
			assertThat(-box.getMinY()).as("%s yMax", label).isCloseTo(expected.yMax, tolerance);
			int expectedRight = expectedAdvance - expected.lsb - (expected.xMax - expected.xMin);
			assertThat(advance - left - box.getWidth()).as("%s right side bearing", label)
				.isCloseTo(expectedRight, tolerance);
		}
	}


	/** A location in the variable font, including the default with all coordinates omitted. */
	private record Instance(String source, String location, int unitsPerEm) {

		Map<String, Double> axes() {
			Map<String, Double> axes = new LinkedHashMap<>();
			if (!this.location.equals("default")) {
				for (String coordinate : this.location.split(" ")) {
					String[] pair = coordinate.split("=");
					axes.put(pair[0], Double.valueOf(pair[1]));
				}
			}
			return axes;
		}

	}


	/** One Unicode mapping with its two advance widths, left bearing and control bounds. */
	private record Glyph(int codePoint, int id, int advance, int hvarAdvance, int lsb,
			int xMin, int yMin, int xMax, int yMax) {

		static Glyph parse(String[] fields) {
			return new Glyph(Integer.parseInt(fields[3], 16), Integer.parseInt(fields[4]), Integer.parseInt(fields[5]),
					Integer.parseInt(fields[6]), Integer.parseInt(fields[7]), Integer.parseInt(fields[8]),
					Integer.parseInt(fields[9]), Integer.parseInt(fields[10]), Integer.parseInt(fields[11]));
		}

	}

}
