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
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Check error classification and locations through the public font and command-line APIs.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class FontFormatExceptionTests {

	private static final Path FIXTURES = Path.of("src/test/resources/fixtures");

	private static final String TRUE_TYPE = "vertical-demo-gvar.ttf";

	private static final String CFF2 = "font-engine/postscript-variable.otf";


	/** Reject the last partial directory entry before trying to follow any table offsets. */
	@ParameterizedTest
	@ValueSource(strings = { TRUE_TYPE, CFF2 })
	void rejectsTruncatedSfntDirectory(String fixture) throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(fixture));
		int directoryEnd = 12 + 16 * new Bytes(source).u16(4);
		for (FontFormatException ex : loadingFailures(Arrays.copyOf(source, directoryEnd - 1))) {
			assertThat(ex.getStage()).isEqualTo(FontFormatException.Stage.SFNT);
			assertThat(ex.getTableTag()).isNull();
			assertThat(ex.getByteOffset()).isEqualTo(12);
		}
	}

	/** Keep the declared length correct so the reader must detect the missing field itself. */
	@ParameterizedTest
	@CsvSource({ "4, 4", "11, 10", "13, 12", "15, 14", "19, 18", "23, 22", "47, 24", "48, 48" })
	void rejectsIncompleteWoff2HeadersAndDirectories(int length, int offset) throws Exception {
		byte[] source = Arrays.copyOf(Files.readAllBytes(FIXTURES.resolve("seedling.woff2")), length);
		if (length >= 12) {
			ByteBuffer.wrap(source).putInt(8, length);
		}
		if (length >= 24) {
			ByteBuffer.wrap(source).putInt(20, 0);
		}
		for (FontFormatException ex : loadingFailures(source)) {
			assertThat(ex.getStage()).isEqualTo(FontFormatException.Stage.WOFF2);
			assertThat(ex.getTableTag()).isNull();
			assertThat(ex.getByteOffset()).isEqualTo(offset);
		}
	}

	/** The WOFF2 length field is at byte eight of the file, outside any table. */
	@Test
	void reportsWoff2HeaderOnBothEntryPoints() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve("seedling.woff2"));
		ByteBuffer.wrap(source).putInt(8, source.length - 1);
		for (FontFormatException ex : loadingFailures(source)) {
			assertThat(ex.getStage()).isEqualTo(FontFormatException.Stage.WOFF2);
			assertThat(ex.getTableTag()).isNull();
			assertThat(ex.getByteOffset()).isEqualTo(8);
			assertThat(ex).hasMessageContaining("WOFF2").hasMessageContaining("byte 8")
				.hasCauseInstanceOf(IllegalArgumentException.class);
		}
	}

	/** Preserve the decoder's own cause and identify the start of the compressed stream. */
	@Test
	void reportsBrotliFailureWithoutExposingInput() {
		byte[] source = new byte[51];
		ByteBuffer.wrap(source).putInt(0x774F4632).putInt(0x10000).putInt(source.length).putShort((short) 1)
			.putInt(20, 1).put(48, (byte) 0).put(49, (byte) 1).put(50, (byte) 0x3F);
		for (FontFormatException ex : loadingFailures(source)) {
			assertThat(ex.getStage()).isEqualTo(FontFormatException.Stage.WOFF2);
			assertThat(ex.getByteOffset()).isEqualTo(50);
			assertThat(ex).hasRootCauseMessage("Brotli data is broken");
		}
	}

	/**
	 * Both outline formats require readable axis definitions during preparation.
	 * @param fixture a valid variable font before truncating its axis table
	 */
	@ParameterizedTest
	@ValueSource(strings = { TRUE_TYPE, CFF2 })
	void reportsTruncatedAxisTable(String fixture) throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(fixture));
		ByteBuffer.wrap(source).putInt(directoryEntryOffset(source, "fvar") + 12, 8);
		for (FontFormatException ex : loadingFailures(source)) {
			assertThat(ex.getStage()).isEqualTo(FontFormatException.Stage.VARIATIONS);
			assertThat(ex.getTableTag()).isEqualTo("fvar");
			assertThat(ex.getByteOffset()).isEqualTo(8);
			assertThat(ex).hasMessageContaining("fvar").hasMessageContaining("byte 8");
		}
	}

	/** Reject unsupported versions, overlapping records and arrays extending past the table. */
	@ParameterizedTest
	@CsvSource({ "0, 2", "4, 12", "8, 65535", "10, 0", "10, 19", "12, 1" })
	void rejectsMalformedAxisDirectory(int field, int value) throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		table(source, "fvar").putShort(field, (short) value);
		checkAxisFailures(source, field);
	}

	/** Named instances must have room for all their coordinates after the axis array. */
	@Test
	void rejectsUndersizedInstanceRecords() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(CFF2));
		table(source, "fvar").putShort(14, (short) 7);
		checkAxisFailures(source, 14);
	}

	/** The flags and name identifier are part of each axis record even when unused. */
	@Test
	void rejectsPartialAxisRecord() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		ByteBuffer.wrap(source).putInt(directoryEntryOffset(source, "fvar") + 12, 32);
		checkAxisFailures(source, 8);
	}

	/** The map exposed by getAxes must never hide a second axis with the same tag. */
	@Test
	void rejectsDuplicateAxisTags() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve("instances/OpenSans-subset.ttf"));
		ByteBuffer axes = table(source, "fvar");
		int first = axes.getShort(4);
		int second = first + axes.getShort(10);
		axes.putInt(second, axes.getInt(first));
		checkAxisFailures(source, second);
	}

	/** Existing argument handlers still catch a format error from an unsupported container. */
	@Test
	void preservesCompatibilityWithoutDumpingFontBytes() {
		byte[] source = "private font contents".getBytes(StandardCharsets.US_ASCII);
		IllegalArgumentException caught = catchThrowableOfType(IllegalArgumentException.class, () -> StaticFont.prepare(source));
		assertThat(caught).isInstanceOf(FontFormatException.class).hasMessageNotContaining("private");
		FontFormatException ex = (FontFormatException) caught;
		assertThat(ex.getStage()).isEqualTo(FontFormatException.Stage.SFNT);
		assertThat(ex.getByteOffset()).isZero();
		assertThat(ex.getTableTag()).isNull();
	}

	/** A glyph needs a valid location format and a metric in each declared direction. */
	@ParameterizedTest
	@CsvSource({ "head, 50, 2", "head, 50, -1", "maxp, 4, 0", "hhea, 34, 6", "vhea, 34, 6" })
	void rejectsInconsistentGlyphHeaders(String tag, int field, int value) throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		table(source, tag).putShort(field, (short) value);
		checkExportFailures(source, tag, field);
	}

	/** Reject a missing final bearing even when only part of the last word is absent. */
	@ParameterizedTest
	@CsvSource({ "hmtx, 10", "hmtx, 11", "vmtx, 10", "vmtx, 11" })
	void rejectsTruncatedBearings(String tag, int length) throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		ByteBuffer.wrap(source).putInt(directoryEntryOffset(source, tag) + 12, length);
		checkExportFailures(source, tag, length);
	}

	/** Check the entire segment map even when exporting the default face. */
	@ParameterizedTest
	@CsvSource({ "6, 0", "6, 2", "8, 1", "8, 9" })
	void rejectsInconsistentAxisMaps(int field, int value) throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(CFF2));
		table(source, "avar").putShort(field, (short) value);
		checkExportFailures(source, "avar", field);
	}

	/** Exercise the variation reader at a non-default weight, including the first shared tuple. */
	@ParameterizedTest
	@CsvSource({ "0, 2", "4, 2", "12, 4", "24, 6", "30, 36", "40, 1" })
	void rejectsInvalidGlyphVariations(int field, int value) throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		table(source, "gvar").putShort(field, (short) value);
		checkExportFailures(source, "gvar", field, Map.of(AxisTags.WEIGHT, 700));
	}

	/** A shared tuple or glyph variation array must fit after the offset directory. */
	@ParameterizedTest
	@CsvSource({ "8, 30", "8, 103", "16, 30", "16, 105" })
	void rejectsInvalidVariationArrayOffsets(int field, int value) throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		table(source, "gvar").putInt(field, value);
		checkExportFailures(source, "gvar", field, Map.of(AxisTags.WEIGHT, 700));
	}

	/** Glyph zero has four phantom points. Its shared point list and deltas occupy six bytes. */
	@ParameterizedTest
	@CsvSource({ "3, 010100800000, 43", "3, 010004800000, 44", "5, 008481010c04, 43", "5, 008381020c04, 45" })
	void rejectsInvalidPackedVariations(int size, String data, int offset) throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		ByteBuffer gvar = table(source, "gvar");
		gvar.putShort(38, (short) size);
		gvar.put(42, HexFormat.of().parseHex(data));
		checkExportFailures(source, "gvar", offset, Map.of(AxisTags.WEIGHT, 700));
	}

	/** Four points need one flag and at most three additional copies. */
	@Test
	void rejectsExcessGlyphFlags() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		ByteBuffer glyf = table(source, "glyf");
		glyf.put(14, (byte) 0x39).put(15, (byte) 3);
		assertThat(StaticFont.prepare(source).style().build()).isNotEmpty();
		glyf.put(15, (byte) 4);
		checkExportFailures(source, "glyf", 15);
	}

	/** A second contour cannot end on the same point as its predecessor. */
	@Test
	void rejectsRepeatedContourEndpoints() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		ByteBuffer glyf = table(source, "glyf");
		glyf.putShort(0, (short) 2).putShort(12, (short) 3).putShort(14, (short) 0);
		glyf.put(16, (byte) 0x39).put(17, (byte) 3);
		checkExportFailures(source, "glyf", 12);
	}

	/** A short loca entry can point beyond the end of the TrueType glyph data. */
	@Test
	void reportsInvalidTrueTypeLocation() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		ByteBuffer bytes = ByteBuffer.wrap(source);
		bytes.putShort(bytes.getInt(directoryEntryOffset(source, "loca") + 8) + 2, (short) 0xFFFF);
		checkExportFailures(source, "loca", 2);
	}

	/** A nested glyph view reports the position in glyf, not in the file or glyph. */
	@Test
	void reportsNestedGlyphOffsetRelativeToItsTable() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		ByteBuffer bytes = ByteBuffer.wrap(source);
		int loca = bytes.getInt(directoryEntryOffset(source, "loca") + 8);
		int start = Short.toUnsignedInt(bytes.getShort(loca + 4));
		// Give glyph two only its contour count. Its first endpoint is ten bytes into the glyph.
		bytes.putShort(loca + 6, (short) (start + 1));
		checkExportFailures(source, "glyf", 2 * start + 10);
	}

	/** Layout readers also use byte buffers, whose bounds errors must keep their cause. */
	@Test
	void classifiesTruncatedLayoutData() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		ByteBuffer.wrap(source).putInt(directoryEntryOffset(source, "GSUB") + 12, 2);
		FontFormatException ex = catchThrowableOfType(FontFormatException.class,
				() -> StaticFont.instantiate(source, Map.of()));
		assertThat(ex.getTableTag()).isEqualTo("GSUB");
		assertThat(ex.getStage()).isEqualTo(FontFormatException.Stage.INSTANTIATION);
		assertThat(ex).hasCauseInstanceOf(IndexOutOfBoundsException.class);
	}

	/** The glyph program reader first examines the CFF2 header when exporting a face. */
	@Test
	void reportsInvalidCff2Header() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(CFF2));
		int offset = ByteBuffer.wrap(source).getInt(directoryEntryOffset(source, "CFF2") + 8);
		source[offset] = 3;
		checkExportFailures(source, "CFF2", 0);
	}

	/** An unsupported transform has a table name but no position in decoded data. */
	@Test
	void reportsUnsupportedWoff2Transform() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve("vertical-demo-gvar-both.woff2"));
		source[68] = 0x4A;
		for (FontFormatException ex : loadingFailures(source)) {
			assertThat(ex.getStage()).isEqualTo(FontFormatException.Stage.WOFF2);
			assertThat(ex.getTableTag()).isEqualTo("glyf");
			assertThat(ex.getByteOffset()).isEqualTo(-1);
			assertThat(ex).hasMessageContaining("transform");
		}
	}

	/** A missing table has a name but no byte position. */
	@Test
	void reportsMissingTable() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		source[directoryEntryOffset(source, "hmtx")] = 'X';
		checkExportFailures(source, "hmtx", -1);
	}

	/** The number of vertical metrics is declared in the header at byte 34. */
	@Test
	void reportsInvalidVerticalMetricCount() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve(TRUE_TYPE));
		ByteBuffer bytes = ByteBuffer.wrap(source);
		bytes.putShort(bytes.getInt(directoryEntryOffset(source, "vhea") + 8) + 34, (short) 0);
		checkExportFailures(source, "vhea", 34);
	}

	/** Invalid caller choices and configured byte budgets do not imply corrupt data. */
	@Test
	void keepsArgumentAndLimitErrorsSeparate() throws Exception {
		byte[] source = Files.readAllBytes(FIXTURES.resolve("seedling.woff2"));
		StaticFont font = StaticFont.prepare(source);
		for (Map<String, ? extends Number> axes : List.of(Map.of("wdth", 2), Map.of("wght", 701),
				Map.of("wght", Double.NaN))) {
			assertThatThrownBy(() -> font.instantiate(axes)).isInstanceOf(IllegalArgumentException.class)
				.isNotInstanceOf(FontFormatException.class);
			assertThatThrownBy(() -> StaticFont.instantiate(source, axes)).isInstanceOf(IllegalArgumentException.class)
				.isNotInstanceOf(FontFormatException.class);
		}
		for (FontLimits limits : List.of(new FontLimits(1, 2048), new FontLimits(source.length, 1))) {
			assertThatThrownBy(() -> StaticFont.prepare(source, limits)).isInstanceOf(IllegalArgumentException.class)
				.isNotInstanceOf(FontFormatException.class);
		}
	}

	/**
	 * Launch the CLI as a named module and check that a format error leaves no output file.
	 * @param directory isolated working files
	 */
	@Test
	void cliReportsTheStageAndLocation(@TempDir Path directory) throws Exception {
		Path source = directory.resolve("invalid.woff2");
		Files.writeString(source, "wOF2");
		Path output = directory.resolve("out.ttf");
		Path log = directory.resolve("cli.log");
		Path java = Path.of(System.getProperty("java.home"), "bin", "java");
		Path classes = Path.of(Convert.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		ProcessBuilder cli = new ProcessBuilder(java.toString(), "--module-path", classes.toString(), "--module",
				"com.pembana.tools.font/" + Convert.class.getName(), source.toString(), output.toString())
			.redirectErrorStream(true)
			.redirectOutput(log.toFile());
		assertThat(awaitExit(cli.start())).isOne();
		assertThat(Files.readString(log)).contains("invalid.woff2", "WOFF2", "byte 4")
			.doesNotContain("Exception in thread", "Caused by:", "wOF2");
		assertThat(output).doesNotExist();
		assertThatThrownBy(() -> Convert.main(new String[] { directory.resolve("missing").toString(), output.toString() }))
			.isInstanceOf(NoSuchFileException.class);
	}

	/**
	 * Stop the child JVM if the test times out or is interrupted.
	 * @param process the running CLI
	 * @return the exit code
	 * @throws InterruptedException if the test is interrupted
	 */
	private static int awaitExit(Process process) throws InterruptedException {
		try {
			assertThat(process.waitFor(30, TimeUnit.SECONDS)).as("CLI exited within 30 seconds").isTrue();
			return process.exitValue();
		}
		finally {
			if (process.isAlive()) {
				process.destroyForcibly();
			}
		}
	}

	/**
	 * Compare the two entry points that load raw bytes.
	 * @param source malformed font
	 * @return failures from preparation and one-shot conversion
	 */
	private static List<FontFormatException> loadingFailures(byte[] source) {
		return List.of(formatFailure(() -> StaticFont.prepare(source)),
				formatFailure(() -> StaticFont.instantiate(source, Map.of())));
	}

	/** Fail at the operation that unexpectedly accepted the malformed font. */
	private static FontFormatException formatFailure(ThrowingCallable operation) {
		FontFormatException failure = catchThrowableOfType(FontFormatException.class, operation);
		assertThat(failure).as("Expected rejection of malformed font data").isNotNull();
		return failure;
	}

	/** Check that axis errors are detected while preparing either type of conversion. */
	private static void checkAxisFailures(byte[] source, int offset) {
		for (FontFormatException ex : loadingFailures(source)) {
			assertThat(ex.getStage()).isEqualTo(FontFormatException.Stage.VARIATIONS);
			assertThat(ex.getTableTag()).isEqualTo("fvar");
			assertThat(ex.getByteOffset()).isEqualTo(offset);
		}
	}

	/**
	 * Check failures deferred until export through the builder and both map entry points.
	 * @param source font with malformed table data
	 * @param tag expected table name
	 * @param offset expected position within that table
	 */
	private static void checkExportFailures(byte[] source, String tag, int offset) {
		checkExportFailures(source, tag, offset, Map.of());
	}

	/** Use the same coordinates on all three export paths, including non-default variations. */
	private static void checkExportFailures(byte[] source, String tag, int offset, Map<String, Integer> axes) {
		StaticFont font = StaticFont.prepare(source);
		StaticFont.StyleBuilder style = font.style();
		axes.forEach(style::axis);
		for (FontFormatException ex : List.of(formatFailure(style::build), formatFailure(() -> font.instantiate(axes)),
				formatFailure(() -> StaticFont.instantiate(source, axes)))) {
			assertThat(ex.getStage()).isEqualTo(FontFormatException.Stage.INSTANTIATION);
			assertThat(ex.getTableTag()).isEqualTo(tag);
			assertThat(ex.getByteOffset()).isEqualTo(offset);
			assertThat(ex).hasMessageContaining(tag).hasCauseInstanceOf(IllegalArgumentException.class);
		}
	}

	/** Limit fixture edits to a single uncompressed table and use table-relative offsets. */
	private static ByteBuffer table(byte[] source, String tag) {
		ByteBuffer data = ByteBuffer.wrap(source);
		int entry = directoryEntryOffset(source, tag);
		return data.slice(data.getInt(entry + 8), data.getInt(entry + 12));
	}

	/**
	 * Find an uncompressed directory record to mutate in a copy of the test fixture.
	 * @param source uncompressed font
	 * @param tag table identifier
	 * @return file position of the directory entry
	 */
	private static int directoryEntryOffset(byte[] source, String tag) {
		Bytes bytes = new Bytes(source);
		for (int i = 0; i < bytes.u16(4); i++) {
			int at = 12 + i * 16;
			if (bytes.tag(at).equals(tag)) {
				return at;
			}
		}
		throw new AssertionError("Missing fixture table " + tag);
	}

}
