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

package com.pembana.tools.font.internal.brotli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Exercise Google's Brotli v1.2.1 compatibility files and enabled Java decoder
 * examples through the same bounded input interface used for WOFF2.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class BrotliCompatibilityTests {

	/** Directory containing the compressed samples referenced by the compatibility cases. */
	private static final Path FIXTURES = Path.of("src/test/resources/fixtures/brotli");


	/** Match the upstream output for both standalone streams and unaligned slices with nonzero neighbors. */
	@ParameterizedTest(name = "{0}")
	@CsvFileSource(resources = "/fixtures/brotli/valid.csv")
	void decodesReferenceStream(String name, int size, String sha256, String input)
			throws IOException, NoSuchAlgorithmException {

		byte[] encoded = (input.endsWith(".br")) ? Files.readAllBytes(FIXTURES.resolve(input))
				: HexFormat.of().parseHex(input);
		byte[] decoded = BrotliDecoder.decompress(encoded, 0, encoded.length, size);
		byte[] digest = MessageDigest.getInstance("SHA-256").digest(decoded);
		assertThat(HexFormat.of().formatHex(digest)).as(name).isEqualTo(sha256);
		for (int offset : new int[] { 1, 3, 7 }) {
			byte[] slice = new byte[offset + encoded.length + 8];
			Arrays.fill(slice, (byte) 0xFF);
			System.arraycopy(encoded, 0, slice, offset, encoded.length);
			byte[] actual = BrotliDecoder.decompress(slice, offset, encoded.length, size);
			assertThat(actual).as("%s at offset %d", name, offset).isEqualTo(decoded);
		}
	}

	/**
	 * Invalid streams have no reliable output length. Exercise small exact sizes
	 * and larger buffers so a short output buffer cannot mask acceptance.
	 */
	@ParameterizedTest(name = "{0}")
	@CsvFileSource(resources = "/fixtures/brotli/invalid.csv")
	void rejectsMalformedStream(String name, String hex) {
		byte[] encoded = HexFormat.of().parseHex(hex);
		for (int size = 0; size <= 64; size++) {
			assertRejected(name, encoded, size);
		}
		for (int size = 128; size <= 65536; size *= 2) {
			assertRejected(name, encoded, size);
		}
	}

	/**
	 * Verify that a malformed stream is rejected for a particular proposed output size.
	 * @param name case name for failure reports
	 * @param encoded malformed compressed bytes
	 * @param size requested output length in bytes
	 */
	private static void assertRejected(String name, byte[] encoded, int size) {
		assertThatIllegalArgumentException().as("%s with output size %d", name, size)
				.isThrownBy(() -> BrotliDecoder.decompress(encoded, 0, encoded.length, size));
	}

}
