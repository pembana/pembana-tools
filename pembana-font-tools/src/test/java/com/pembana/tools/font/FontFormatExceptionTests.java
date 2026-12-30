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
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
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
		return List.of(catchThrowableOfType(FontFormatException.class, () -> StaticFont.prepare(source)),
				catchThrowableOfType(FontFormatException.class, () -> StaticFont.instantiate(source, Map.of())));
	}

	/**
	 * Check failures deferred until export through the builder and both map entry points.
	 * @param source font with malformed table data
	 * @param tag expected table name
	 * @param offset expected position within that table
	 */
	private static void checkExportFailures(byte[] source, String tag, int offset) {
		StaticFont font = StaticFont.prepare(source);
		for (FontFormatException ex : List.of(catchThrowableOfType(FontFormatException.class, font.style()::build),
				catchThrowableOfType(FontFormatException.class, () -> font.instantiate(Map.of())),
				catchThrowableOfType(FontFormatException.class, () -> StaticFont.instantiate(source, Map.of())))) {
			assertThat(ex.getStage()).isEqualTo(FontFormatException.Stage.INSTANTIATION);
			assertThat(ex.getTableTag()).isEqualTo(tag);
			assertThat(ex.getByteOffset()).isEqualTo(offset);
			assertThat(ex).hasMessageContaining(tag).hasCauseInstanceOf(IllegalArgumentException.class);
		}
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
