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
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Exercise font loading budgets with small fixtures, including declarations
 * that would require multi-gigabyte buffers if trusted.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class FontLimitsTests {

	/** Root directory for the fonts used to check input and decoded size limits. */
	private static final Path FIXTURES = Path.of("src/test/resources/fixtures");


	/** Check the default byte limits and reject zero or negative limits. */
	@Test
	void validatesLimits() {
		assertThat(FontLimits.DEFAULT.maxInputBytes()).isEqualTo(64 * 1024 * 1024);
		assertThat(FontLimits.DEFAULT.maxDecodedBytes()).isEqualTo(128 * 1024 * 1024);
		for (int invalid : new int[] { -1, 0 }) {
			assertThatIllegalArgumentException().isThrownBy(() -> new FontLimits(invalid, 1));
			assertThatIllegalArgumentException().isThrownBy(() -> new FontLimits(1, invalid));
		}
	}

	/**
	 * Check both boundaries independently and preserve output for both advance policies.
	 * Figtree expands past its 63984-byte SFNT declaration when restoring long offsets.
	 */
	@ParameterizedTest(name = "{0}")
	@CsvSource({ "vertical-demo-gvar.ttf, 1616", "font-engine/postscript-variable.otf, 66576",
			"seedling.woff2, 1280", "figtree/Figtree-Variable.woff2, 64639" })
	void enforcesInclusiveLimits(String fixture, int decoded) throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(fixture));
		for (int extra : new int[] { 0, 1 }) {
			FontLimits limits = new FontLimits(source.length + extra, decoded + extra);
			StaticFont font = StaticFont.prepare(source, limits);
			for (StaticFont.Advances advances : StaticFont.Advances.values()) {
				byte[] expected = StaticFont.instantiate(source, Map.of(), advances);
				assertThat(font.instantiate(Map.of(), advances)).isEqualTo(expected);
				assertThat(StaticFont.instantiate(source, Map.of(), advances, limits)).isEqualTo(expected);
			}
		}
		assertRejected(source, new FontLimits(source.length - 1, decoded), "Font input exceeds");
		assertRejected(source, new FontLimits(source.length, decoded - 1), "exceeds");
	}

	/** Each SFNT range fits the file, but their sum exceeds the decoded limit. */
	@Test
	void countsOverlappingTables() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve("vertical-demo-gvar.ttf"));
		ByteBuffer.wrap(source).putInt(20, 0).putInt(24, source.length);
		assertRejected(source, new FontLimits(source.length, source.length), "Decoded font exceeds");
	}

	/** An understated header cannot hide cumulative original lengths or their alignment padding. */
	@Test
	void checksOriginalDirectoryBeforeDecompression() {
		// 44 bytes of SFNT directory and two padded tables of 32 bytes each.
		byte[] source = woff2(2, "001f011f");
		assertRejected(source, new FontLimits(source.length, 107), "Decoded font exceeds");
		assertRejected(woff2(1, "0087ffffff7f"), FontLimits.DEFAULT, "Decoded font exceeds");
	}

	/** The transformed glyf and hmtx sizes plus cmap would wrap a 32-bit sum to one. */
	@Test
	void sumsTransformedLengthsBeforeNarrowing() {
		byte[] source = woff2(3, "0a0187ffffff7f430187ffffff7f0003");
		assertRejected(source, FontLimits.DEFAULT, "Brotli stream exceeds");
	}

	/** Bound the declared SFNT size even if the actual tables are small. */
	@Test
	void defaultsProtectExistingEntryPoints() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve("seedling.woff2"));
		ByteBuffer.wrap(source).putInt(16, Integer.MAX_VALUE);
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(source))
			.withMessageContaining("Decoded font exceeds");
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.instantiate(source, Map.of()))
			.withMessageContaining("Decoded font exceeds");
		assertThatIllegalArgumentException().isThrownBy(() -> StaticTrueType.instantiate(source, Map.of()))
			.withMessageContaining("Decoded font exceeds");
	}

	/** Allow an explicit higher limit without allocating the advisory SFNT size or changing the defaults. */
	@Test
	void overridesLimitsForOneLoad() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve("seedling.woff2"));
		byte[] expected = StaticFont.instantiate(source, Map.of());
		int declared = FontLimits.DEFAULT.maxDecodedBytes() + 1;
		ByteBuffer.wrap(source).putInt(16, declared);
		FontLimits limits = new FontLimits(source.length, declared);
		assertThat(StaticFont.prepare(source, limits).instantiate(Map.of())).isEqualTo(expected);
		assertThat(StaticFont.instantiate(source, Map.of(), StaticFont.Advances.STATIC, limits)).isEqualTo(expected);
		assertRejected(source, FontLimits.DEFAULT, "Decoded font exceeds");
	}

	/** Short source offsets expand to four bytes each before any glyphs are written. */
	@Test
	void reservesRestoredLocations() {
		Bytes header = new Bytes(HexFormat.of().parseHex("0000000000050000"));
		assertThatIllegalArgumentException().isThrownBy(() -> new GlyphTables(header, 12, 23))
			.withMessageContaining("loca exceeds");
	}

	/** Bulk copies and individual writes share the remaining outline space. */
	@Test
	void boundsRestoredTableGrowth() {
		Output out = new Output(1, 5);
		out.u16(1);
		assertThatIllegalArgumentException().isThrownBy(() -> out.writeBytes(new byte[4]));
		out.writeBytes(new byte[3]);
		assertThat(out.size()).isEqualTo(5);
		assertThatIllegalArgumentException().isThrownBy(() -> out.write(0));
	}

	/** Check the container, directory and compressed slice before accepting a truncated file. */
	@Test
	void rejectsTruncatedWoff2() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve("seedling.woff2"));
		byte[] cut = Arrays.copyOf(source, source.length - 4);
		assertRejected(cut, FontLimits.DEFAULT, "file length");
		ByteBuffer.wrap(cut).putInt(8, cut.length);
		assertRejected(cut, FontLimits.DEFAULT, "Truncated WOFF2");
		ByteBuffer.wrap(source).putShort(12, (short) 0xFFFF);
		assertRejected(source, FontLimits.DEFAULT, "Truncated WOFF2 directory");
		ByteBuffer.wrap(source).putInt(20, Integer.MAX_VALUE);
		assertRejected(source, FontLimits.DEFAULT, "Truncated WOFF2");
	}

	/**
	 * Create a minimal WOFF2 file with a one-byte empty Brotli stream so a test can isolate
	 * errors in the table directory.
	 * @param count number of tables to declare in the header
	 * @param directory directory bytes written as hexadecimal text
	 * @return the constructed file, including any intentional inconsistencies
	 */
	private static byte[] woff2(int count, String directory) {
		byte[] entries = HexFormat.of().parseHex(directory);
		ByteBuffer file = ByteBuffer.allocate(48 + entries.length + 1);
		file.putInt(0x774F4632).putInt(0x10000).putInt(file.capacity()).putShort((short) count);
		file.putInt(20, 1);
		file.position(48).put(entries).put((byte) 0x3F);
		return file.array();
	}

	/**
	 * Check that preparing a font and converting it directly both reject the same input for the
	 * expected reason.
	 * @param source font data to try
	 * @param limits size limits to enforce
	 * @param message text expected in both error messages
	 */
	private static void assertRejected(byte[] source, FontLimits limits, String message) {
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(source, limits))
			.withMessageContaining(message);
		assertThatIllegalArgumentException()
			.isThrownBy(() -> StaticFont.instantiate(source, Map.of(), StaticFont.Advances.HVAR, limits))
			.withMessageContaining(message);
	}

}
