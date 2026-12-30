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
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verify that paths, streams and byte arrays produce independent, reusable fonts.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class FontSourceTests {

	private static final Path FIXTURES = Path.of("src/test/resources/fixtures");


	/**
	 * Export two weights after closing the stream, clearing its data and deleting the file.
	 * @param fixture variable font with TrueType or CFF2 outlines
	 * @param directory temporary directory for the source file
	 */
	@ParameterizedTest
	@ValueSource(strings = { "seedling.woff2", "vertical-demo-gvar.ttf", "font-engine/postscript-variable.otf" })
	void matchesByteArrayAfterClosingSources(String fixture, @TempDir Path directory) throws Exception {
		byte[] data = Files.readAllBytes(FIXTURES.resolve(fixture));
		StaticFont expected = StaticFont.prepare(data);
		Path file = Files.write(directory.resolve("source.font"), data);
		StaticFont fromPath = StaticFont.prepare(file);
		Files.delete(file);
		StaticFont fromStream;
		try (ShortReadStream input = new ShortReadStream(data)) {
			fromStream = StaticFont.prepare(input);
			assertThat(input.closed).isFalse();
			assertThat(input.read()).isEqualTo(-1);
		}
		Arrays.fill(data, (byte) 0);
		for (StaticFont font : new StaticFont[] { fromPath, fromStream }) {
			assertThat(font.getAxes()).containsExactlyEntriesOf(expected.getAxes());
			assertThat(font.getOutputFormat()).isEqualTo(expected.getOutputFormat());
			assertThat(font.instantiate(Map.of())).isEqualTo(expected.instantiate(Map.of()));
			Map<String, Integer> bold = Map.of("wght", 700);
			assertThat(font.instantiate(bold)).isEqualTo(expected.instantiate(bold));
		}
	}

	/** An exact input limit applies to the remaining bytes, even after a prefix was read. */
	@Test
	void readsFromCurrentPositionWithinLimits() throws Exception {
		Path path = FIXTURES.resolve("seedling.woff2");
		byte[] data = Files.readAllBytes(path);
		byte[] prefixed = new byte[data.length + 1];
		System.arraycopy(data, 0, prefixed, 1, data.length);
		FontLimits limits = new FontLimits(data.length, 1280);
		try (ShortReadStream input = new ShortReadStream(prefixed)) {
			assertThat(input.read()).isZero();
			StaticFont font = StaticFont.prepare(input, limits);
			assertThat(font.instantiate(Map.of())).isEqualTo(StaticFont.prepare(path, limits).instantiate(Map.of()));
			assertThat(input.closed).isFalse();
		}
	}

	/** Reject an oversized input after one lookahead byte, leaving the rest for the caller. */
	@Test
	void stopsAtInputLimit() throws Exception {
		Path path = FIXTURES.resolve("seedling.woff2");
		FontLimits limits = new FontLimits(10, 1280);
		try (ShortReadStream input = new ShortReadStream(Files.readAllBytes(path))) {
			assertThatThrownBy(() -> StaticFont.prepare(input, limits)).isInstanceOf(IllegalArgumentException.class)
				.isNotInstanceOf(FontFormatException.class).hasMessageContaining("Font input exceeds");
			assertThat(input.position).isEqualTo(11);
			assertThat(input.closed).isFalse();
		}
		assertThatThrownBy(() -> StaticFont.prepare(path, limits)).isInstanceOf(IllegalArgumentException.class)
			.isNotInstanceOf(FontFormatException.class).hasMessageContaining("Font input exceeds");
	}

	/** A compressed file that fits the input budget can still exceed the decoded limit. */
	@Test
	void enforcesDecodedLimitForBothSources() throws Exception {
		Path path = FIXTURES.resolve("seedling.woff2");
		FontLimits limits = new FontLimits(Integer.MAX_VALUE, 1279);
		try (ShortReadStream input = new ShortReadStream(Files.readAllBytes(path))) {
			assertThatThrownBy(() -> StaticFont.prepare(input, limits)).isInstanceOf(IllegalArgumentException.class)
				.isNotInstanceOf(FontFormatException.class).hasMessageContaining("Decoded font exceeds");
			assertThat(input.closed).isFalse();
		}
		assertThatThrownBy(() -> StaticFont.prepare(path, limits)).isInstanceOf(IllegalArgumentException.class)
			.isNotInstanceOf(FontFormatException.class).hasMessageContaining("Decoded font exceeds");
	}

	/** A read error after a partial header must reach the caller before decoding starts. */
	@Test
	void preservesReadFailures() {
		IOException failure = new IOException("Interrupted font read");
		try (ShortReadStream input = new ShortReadStream(new byte[] { 'w', 'O', 'F' })) {
			input.failure = failure;
			assertThatThrownBy(() -> StaticFont.prepare(input)).isSameAs(failure);
			assertThat(input.closed).isFalse();
		}
	}

	/**
	 * Keep malformed data distinct from failures opening a path.
	 * @param directory temporary directory for an incomplete font
	 */
	@Test
	void distinguishesInvalidFontsFromMissingFiles(@TempDir Path directory) throws Exception {
		byte[] truncated = { 'w', 'O', 'F', '2' };
		try (ShortReadStream input = new ShortReadStream(truncated)) {
			assertThatThrownBy(() -> StaticFont.prepare(input)).isInstanceOf(FontFormatException.class)
				.hasMessageContaining("WOFF2");
			assertThat(input.closed).isFalse();
		}
		Path path = Files.write(directory.resolve("invalid.woff2"), truncated);
		assertThatThrownBy(() -> StaticFont.prepare(path)).isInstanceOf(FontFormatException.class)
			.hasMessageContaining("WOFF2");
		Files.delete(path);
		assertThatThrownBy(() -> StaticFont.prepare(path)).isInstanceOf(NoSuchFileException.class);
	}


	/**
	 * Return at most three bytes per read without advertising how many bytes remain.
	 *
	 * @author Gunnar Hillert
	 */
	@NullMarked
	private static final class ShortReadStream extends InputStream {

		private final byte[] data;

		private int position;

		private boolean closed;

		private @Nullable IOException failure;


		ShortReadStream(byte[] data) {
			this.data = data;
		}

		@Override
		public int read() throws IOException {
			if (this.position < this.data.length) {
				return this.data[this.position++] & 0xFF;
			}
			if (this.failure != null) {
				throw this.failure;
			}
			return -1;
		}

		@Override
		public int read(byte[] buffer, int offset, int length) throws IOException {
			return super.read(buffer, offset, Math.min(length, 3));
		}

		@Override
		public void close() {
			this.closed = true;
		}

	}

}
