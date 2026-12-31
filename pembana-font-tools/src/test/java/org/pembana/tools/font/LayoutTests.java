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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verify positioning and vertical metrics with small authored fonts.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class LayoutTests {

	/**
	 * Report which expected positioning or substitution rule failed.
	 * @param condition whether the layout is as expected
	 * @param message description shown on failure
	 */
	private static void check(boolean condition, String message) {
		assertThat(condition).as(message).isTrue();
	}

	/** Resolve vertical metrics while retaining color layers and layout. */
	@Test
	void verticalMetricsAndLayout() throws Exception {
		var dir = Path.of("src/test/resources/fixtures");
		for (String metric : new String[] { "gvar", "vvar" }) {
			var variable = Files.readAllBytes(dir.resolve("vertical-demo-" + metric + ".ttf"));
			var source = new Tables(variable);
			for (int weight : new int[] { 400, 550, 700 }) {
				var location = Map.of("wght", weight);
				byte[] bytes = StaticFont.instantiate(variable, location);
				var face = new Tables(bytes);
				check(!face.has("fvar") && !face.has("MVAR") && !face.has("gvar") && !face.has("VVAR"),
						"Unresolved axis");
				double scale = (weight - 400) / 300.0;
				for (int i = 0; i < 5; i++) {
					check(face.need("vmtx").u16(4 * i) == 1000 + (8 + i * 4) * scale, "Vertical advance");
					check(face.need("vmtx").i16(4 * i + 2) == 800 - 100 * i + 12 * scale, "Vertical top bearing");
				}
				check(face.need("vhea").i16(4) == 500 + scale * 24, "Vertical ascender");
				check(face.need("vhea").i16(6) == -500 - scale * 20, "Vertical descender");
				check(face.need("vhea").i16(8) == scale * 8, "Vertical line gap");
				for (String tag : new String[] { "COLR", "CPAL", "GSUB", "GPOS" }) {
					check(Arrays.equals(source.copy(tag), face.copy(tag)), tag + " changed");
				}
				check(Arrays.equals(bytes, StaticTrueType.instantiate(variable, location)),
						"Compatibility entry point");
				assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.instantiate(bytes, location));
			}
		}
	}

	/** Keep both feature offsets correct when only the first replacement has to move. */
	@Test
	void relocatesFeaturesBeforeTheFeatureList() {
		var layout = ByteBuffer.allocate(86);
		layout.putInt(0, 0x10001).putShort(6, (short) 64).putInt(10, 14);
		// One unconditional variation at 14 points to the substitution table at 30.
		layout.position(14).putInt(0x10000).putInt(1).putInt(0).putInt(16);
		layout.putInt(0x10000).putShort((short) 2);
		layout.putShort((short) 0).putInt(18).putShort((short) 1).putInt(50);
		// Replacement features at 48 and 80 sit on opposite sides of the list at 64.
		layout.position(48).putShort((short) 0).putShort((short) 1).putShort((short) 3);
		layout.putShort(64, (short) 2);
		layout.position(80).putShort((short) 0).putShort((short) 1).putShort((short) 5);
		var tables = new TreeMap<String, byte[]>();
		tables.put("GSUB", layout.array());

		StaticLayout.freeze(new double[0], tables);

		var result = new Bytes(Objects.requireNonNull(tables.get("GSUB")));
		assertThat(result.u32(0)).isEqualTo(0x10000);
		assertThat(result.u32(10)).isZero();
		assertThat(result.length()).isEqualTo(92);
		assertThat(64 + result.u16(70)).isEqualTo(86);
		assertThat(result.u16(90)).isEqualTo(3);
		assertThat(64 + result.u16(76)).isEqualTo(80);
		assertThat(result.u16(84)).isEqualTo(5);
	}

	/** Preserve explicit vertical origins and use the default for the other glyphs. */
	@Test
	void writesOnlyNonDefaultVerticalOrigins() throws Exception {
		var source = new Tables(Files.readAllBytes(Path.of("src/test/resources/fixtures/vertical-demo-gvar.ttf")));
		var origins = ByteBuffer.allocate(16);
		origins.putInt(0x10000).putShort((short) 800).putShort((short) 2);
		origins.putShort((short) 1).putShort((short) 820).putShort((short) 3).putShort((short) 800);
		source.add("VORG", new Bytes(origins.array()));
		var axes = VariationUtils.axes(source.need("fvar"));
		var face = new VariableFace(source, axes, Map.of(), StaticFont.Advances.STATIC);
		var metrics = new StaticMetrics(face);
		var bounds = new StaticMetrics.Bounds(0, 0, 100, 500, false);
		for (int i = 0; i < face.glyphCount(); i++) {
			metrics.glyph(i, 600, bounds, null);
		}
		var output = new TreeMap<String, byte[]>();
		for (String tag : new String[] { "head", "hhea", "vhea", "OS/2", "post" }) {
			output.put(tag, source.copy(tag));
		}
		metrics.finish(output);
		var result = new Bytes(Objects.requireNonNull(output.get("VORG")));
		assertThat(result.length()).isEqualTo(12);
		assertThat(result.u16(4)).isEqualTo(800);
		assertThat(result.u16(6)).isOne();
		assertThat(result.u16(8)).isOne();
		assertThat(result.i16(10)).isEqualTo(820);
		var vertical = new Bytes(Objects.requireNonNull(output.get("vmtx")));
		assertThat(vertical.i16(2)).isEqualTo(300);
		assertThat(vertical.i16(6)).isEqualTo(320);
	}

	/** Round relative mark coordinates after applying both deltas. */
	@Test
	void fractionalMarkPosition() {
		// A mark at 20 1/3 and a base at 50 2/3 must yield 30. Rounding separately yields 31.
		var gdef = ByteBuffer.allocate(64);
		gdef.putInt(0, 0x10003).putInt(14, 18);
		gdef.position(18);
		gdef.putShort((short) 1).putInt(12).putShort((short) 1).putInt(22);
		for (int word : new int[] { 1, 1, 0, 16384, 16384, 2, 1, 1, 0, 1, 2 }) {
			gdef.putShort((short) word);
		}
		var gpos = ByteBuffer.allocate(100);
		gpos.putInt(0x10000).putShort((short) 0).putShort((short) 0).putShort((short) 10);
		// 10 list, 14 lookup, 22 mark attachment, 34/40 coverages, 46 marks, 68 bases.
		for (int word : new int[] { 1, 4, 4, 0, 1, 8, 1, 12, 18, 1, 24, 46, 1, 1, 1, 1, 1, 2, 1, 0, 6, 3, 20, 0, 10, 0,
				0, 0, 0x8000, 1, 4, 3, 50, 0, 10, 0, 0, 1, 0x8000 }) {
			gpos.putShort((short) word);
		}
		var tables = new TreeMap<String, byte[]>();
		tables.put("GPOS", gpos.array());
		tables.put("GDEF", gdef.array());
		StaticLayout.freeze(new double[] { 1.0 / 3 }, tables);
		var pos = new Bytes(tables.get("GPOS"));
		var lookup = requiredReference(requiredReference(pos, 8), 2);
		var extension = requiredReference(lookup, 6);
		var markBase = extension.requiredRef32(4);
		int mark = requiredReference(requiredReference(markBase, 8), 4).i16(2);
		int base = requiredReference(requiredReference(markBase, 10), 2).i16(2);
		check(base - mark == 30, "Incorrect mark attachment");
	}

	/**
	 * Follow a required two-byte offset when inspecting a rewritten layout rule.
	 * @param table record containing the offset
	 * @param at byte position of the offset
	 * @return the referenced layout data
	 */
	private static Bytes requiredReference(Bytes table, int at) {
		Bytes result = table.ref16(at);
		if (result == null) {
			throw new IllegalStateException("Missing layout offset at " + at);
		}
		return result;
	}

	/** Resolve the default and language-specific baselines and a ligature caret at half weight. */
	@Test
	void appliesBaselineAndCaretVariations() {
		var base = ByteBuffer.allocate(112);
		base.putInt(0x10001).putShort((short) 12).putShort((short) 0).putInt(80);
		// 12 Axis, 16 BaseScriptList (latn), 24 BaseScript (ENG ), 36 BaseValues, 42 and 48 MinMax.
		for (int word : new int[] { 0, 4, 1, 0x6C61, 0x746E, 8, 12, 18, 1, 0x454E, 0x4720, 24, 0, 1, 18, 18, 0, 0, 0,
				18, 0 }) {
			base.putShort((short) word);
		}
		// All three format 3 coordinates point at the same VariationIndex at 72.
		for (int i = 0; i < 3; i++) {
			base.putShort((short) 3).putShort((short) (100 * i)).putShort((short) (18 - 6 * i));
		}
		writePositionVariation(base);
		var gdef = ByteBuffer.allocate(112);
		gdef.putInt(0, 0x10003).putShort(8, (short) 18).putInt(14, 80).position(18);
		// 18 LigCaretList, 24 LigGlyph, 28 CaretValue.
		for (int word : new int[] { 0, 1, 6, 1, 4, 3, 40, 6 }) {
			gdef.putShort((short) word);
		}
		writePositionVariation(gdef);
		var tables = new TreeMap<String, byte[]>();
		tables.put("BASE", base.array());
		tables.put("GDEF", gdef.array());
		StaticLayout.freeze(new double[] { 0.5 }, tables);
		assertThat(base.getInt(0)).isEqualTo(0x10000);
		assertThat(base.getInt(8)).isZero();
		assertThat(gdef.getInt(0)).isEqualTo(0x10002);
		assertThat(gdef.getInt(14)).isZero();
		for (int i = 0; i < 3; i++) {
			assertThat(base.getShort(54 + 6 * i)).isOne();
			assertThat(base.getShort(56 + 6 * i)).isEqualTo((short) (5 + 100 * i));
			assertThat(base.getShort(58 + 6 * i)).isZero();
		}
		assertThat(gdef.getShort(28)).isOne();
		assertThat(gdef.getShort(30)).isEqualTo((short) 45);
		assertThat(gdef.getShort(32)).isZero();
	}

	/**
	 * Write a test adjustment that moves a position by ten units at the axis maximum and five
	 * units halfway there.
	 * @param table buffer positioned at the reference to the adjustment
	 */
	private static void writePositionVariation(ByteBuffer table) {
		// Index (0, 0) addresses the only delta (+10 at the axis maximum) in the store at 80.
		table.putShort((short) 0).putShort((short) 0).putShort((short) 0x8000);
		table.position(80);
		table.putShort((short) 1).putInt(12).putShort((short) 1).putInt(22);
		for (int word : new int[] { 1, 1, 0, 16384, 16384, 1, 1, 1, 0, 10 }) {
			table.putShort((short) word);
		}
	}

}
