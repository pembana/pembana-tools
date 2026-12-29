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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Exercise directory and stream validation before any outline processing.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class FontInputTests {

	/** Root directory for the sample fonts used to exercise input handling. */
	private static final Path FIXTURES = Path.of("src/test/resources/fixtures");


	/** Reject font collections in both the SFNT and WOFF2 containers. */
	@Test
	void rejectsCollections() throws Exception {
		byte[] collection = { 't', 't', 'c', 'f' };
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(collection))
			.withMessageContaining("single OpenType");
		byte[] compressed = Files.readAllBytes(FIXTURES.resolve("seedling.woff2"));
		System.arraycopy(collection, 0, compressed, 4, collection.length);
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(compressed))
			.withMessageContaining("collections");
	}

	/** Prevent an ambiguous directory from silently replacing an earlier table. */
	@Test
	void rejectsRepeatedTableTags() throws Exception {
		byte[] data = Files.readAllBytes(FIXTURES.resolve("vertical-demo-gvar.ttf"));
		// Each 16-byte directory record starts with its tag after the 12-byte SFNT header.
		System.arraycopy(data, 12, data, 28, 4);
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(data))
			.withMessageContaining("Duplicate table");
	}

	/** Validate both ends of a table before exposing its bytes to the reader. */
	@Test
	void rejectsTableOutsideTheFont() throws Exception {
		byte[] data = Files.readAllBytes(FIXTURES.resolve("vertical-demo-gvar.ttf"));
		ByteBuffer directory = ByteBuffer.wrap(data);
		directory.putInt(20, data.length - 1);
		directory.putInt(24, 2);
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(data))
			.withMessageContaining("cut off");
		directory.putInt(20, Integer.MAX_VALUE);
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(data));
		directory.putInt(20, -1);
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(data));
	}

	/** All four legal combinations of outline and horizontal metric transforms produce the same faces. */
	@ParameterizedTest
	@ValueSource(strings = { "default", "metrics", "both" })
	void restoresOptionalTransformsIndependently(String variant) throws Exception {
		Path plain = FIXTURES.resolve("vertical-demo-gvar-plain.woff2");
		StaticFont reference = StaticFont.prepare(Files.readAllBytes(plain));
		Path file = FIXTURES.resolve("vertical-demo-gvar-" + variant + ".woff2");
		StaticFont font = StaticFont.prepare(Files.readAllBytes(file));
		assertThat(font.instantiate(Map.of())).isEqualTo(reference.instantiate(Map.of()));
		Map<String, Integer> bold = Map.of("wght", 700);
		assertThat(font.instantiate(bold)).isEqualTo(reference.instantiate(bold));
	}

	/** Keep the original directory lengths while changing only the two transform version bits. */
	@ParameterizedTest
	@CsvSource({ "68, 10, 1", "68, 10, 2", "80, 11, 1", "80, 11, 2", "77, 3, 2", "77, 3, 3", "73, 1, 1" })
	void rejectsUnknownTransformVersions(int offset, int tagIndex, int version) throws Exception {
		byte[] file = Files.readAllBytes(FIXTURES.resolve("vertical-demo-gvar-both.woff2"));
		assertThat(file[offset] & 0x3F).isEqualTo(tagIndex);
		file[offset] = (byte) (tagIndex | version << 6);
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(file))
			.withMessageContaining("transform");
	}

	/** Five glyphs with short offsets require six two-byte entries and no transformed loca payload. */
	@Test
	void validatesTransformedLocationLengths() throws Exception {
		byte[] file = Files.readAllBytes(FIXTURES.resolve("vertical-demo-gvar-both.woff2"));
		assertThat(file[80]).isEqualTo((byte) 11);
		file[81] = 24;
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(file)).withMessageContaining("loca");
		file[81] = 12;
		file[82] = 1;
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(file)).withMessageContaining("loca");
	}

	/** Keep the payload size intact but truncate head before the second offset-format byte. */
	@Test
	void rejectsTruncatedHeaderDuringOutlineRestoration() throws Exception {
		byte[] file = Files.readAllBytes(FIXTURES.resolve("vertical-demo-gvar-both.woff2"));
		// The adjacent head and hhea entries use single-byte lengths in this fixture.
		assertThat(file[74]).isEqualTo((byte) 54);
		assertThat(file[76]).isEqualTo((byte) 36);
		file[74] -= 3;
		file[76] += 3;
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(file))
			.withMessageContaining("Truncated head");
	}

	/** Reconstruct only the omitted bearings. Explicit bearings can differ from the outline bounds. */
	@ParameterizedTest
	@CsvSource({ "010258000B0015001F0029, 02580000000B0015001F0029", "020258FFFF, 0258FFFF000A0014001E0028" })
	void preservesExplicitBearings(String encoded, String expected) throws Exception {
		Tables tables = new Tables(Files.readAllBytes(FIXTURES.resolve("vertical-demo-gvar.ttf")));
		tables.replace("hmtx", HexFormat.of().parseHex(encoded));
		assertThat(GlyphTables.hmtx(tables, null, 12)).isEqualTo(HexFormat.of().parseHex(expected));
	}

	/** Reject missing omission flags, reserved flags, truncated advances and trailing data. */
	@ParameterizedTest
	@ValueSource(strings = { "0002580000000A0014001E0028", "070258", "0302", "03025800" })
	void rejectsMalformedHorizontalMetrics(String encoded) throws Exception {
		Tables tables = new Tables(Files.readAllBytes(FIXTURES.resolve("vertical-demo-gvar.ttf")));
		tables.replace("hmtx", HexFormat.of().parseHex(encoded));
		assertThatIllegalArgumentException().isThrownBy(() -> GlyphTables.hmtx(tables, null, 12));
	}

	/** Long offsets can refer to a completely empty outline table. Every derived bearing is then zero. */
	@Test
	void readsEmptyOutlinesWithLongOffsets() throws Exception {
		Tables tables = new Tables(Files.readAllBytes(FIXTURES.resolve("vertical-demo-gvar.ttf")));
		byte[] head = tables.copy("head");
		head[51] = 1;
		tables.replace("head", head);
		tables.replace("loca", new byte[24]);
		tables.replace("glyf", new byte[0]);
		tables.replace("hmtx", new byte[] { 3, 2, 88 });
		assertThat(GlyphTables.hmtx(tables, null, 12)).isEqualTo(HexFormat.of().parseHex("025800000000000000000000"));
		assertThatIllegalArgumentException().isThrownBy(() -> GlyphTables.hmtx(tables, null, 11))
			.withMessageContaining("hmtx exceeds");
	}

	/** Reject a reserved field or option in the transformed glyph header before reading the streams. */
	@ParameterizedTest
	@ValueSource(strings = { "0001000000050000", "0000000200050000" })
	void rejectsReservedOutlineFlags(String header) {
		Bytes table = new Bytes(HexFormat.of().parseHex(header));
		assertThatIllegalArgumentException().isThrownBy(() -> new GlyphTables(table, 12, 128))
			.withMessageContaining("outlines");
	}

	/** Reject a leading zero group and lengths that overflow the supported buffer size. */
	@Test
	void validatesCompressedTableLengths() {
		byte[] leadingZero = { (byte) 0x80, 1 };
		byte[] overflow = { (byte) 0x88, (byte) 0x80, (byte) 0x80, (byte) 0x80, 0 };
		byte[] unfinished = { (byte) 0x81, (byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80 };
		for (byte[] data : new byte[][] { leadingZero, overflow, unfinished }) {
			assertThatIllegalArgumentException().isThrownBy(() -> new Stream(data).base128())
				.withMessageContaining("malformed number");
		}
	}

	/** Decode every WOFF2 255UInt16 encoding without consuming the next number. */
	@Test
	void decodesAdjacentShortIntegers() {
		byte[] data = { (byte) 252, (byte) 255, 1, (byte) 254, 1, (byte) 253, (byte) 255, (byte) 255 };
		Stream input = new Stream(data);
		assertThat(input.short255()).isEqualTo(252);
		assertThat(input.short255()).isEqualTo(254);
		assertThat(input.short255()).isEqualTo(507);
		assertThat(input.short255()).isEqualTo(65535);
		assertThatIllegalArgumentException().isThrownBy(input::short255);
	}

}
