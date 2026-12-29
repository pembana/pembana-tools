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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;

import org.brotli.dec.BrotliInputStream;

/**
 * Compare both Java decoders with the original bytes across Brotli compression
 * levels and window sizes. Run with the pinned upstream encoder and decoder.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
public final class CompareBrotli {

	/** Reports how many streams both decoders reproduced correctly. */
	private static final System.Logger logger = System.getLogger(CompareBrotli.class.getName());


	/** Keep the comparison driver as a standalone command. */
	private CompareBrotli() {
	}

	/**
	 * Encode deterministic samples and verify the contents of each decoded stream.
	 * @param args the upstream encoder and a working directory
	 * @throws IOException if a file or process cannot be read
	 * @throws InterruptedException if compression is interrupted
	 */
	public static void main(String[] args) throws IOException, InterruptedException {
		Path directory = Path.of(args[1]);
		Path input = directory.resolve("input");
		Path output = directory.resolve("output.br");
		int streams = 0;
		for (byte[] sample : samples()) {
			Files.write(input, sample);
			for (int quality = 0; quality <= 11; quality++) {
				for (int window : new int[] { 10, 16, 17, 22, 24 }) {
					String description = "size=" + sample.length + ", quality=" + quality + ", window=" + window;
					Process encoder = new ProcessBuilder(args[0], "-q", Integer.toString(quality), "-w",
							Integer.toString(window), "-f", "-o", output.toString(), input.toString()).inheritIO().start();
					if (encoder.waitFor() != 0) {
						throw new IOException("Encoding failed for " + description);
					}
					compare(Files.readAllBytes(output), sample, description);
					streams++;
				}
			}
		}
		logger.log(System.Logger.Level.INFO, "Both decoders matched the original bytes for {0} streams.", streams);
	}

	/**
	 * Prepare repeatable inputs that exercise very different amounts of repetition.
	 * @return empty data, multilingual text, seeded noise and a repeating pattern
	 */
	private static byte[][] samples() {
		byte[] noise = new byte[4097];
		new Random(7932).nextBytes(noise);
		byte[] repeated = new byte[65537];
		for (int i = 0; i < repeated.length; i++) {
			repeated[i] = noise[i % 1021];
		}
		byte[] text = "Brotli compression, dictionary words, café, 日本語 and 🌱.\n".repeat(80)
				.getBytes(StandardCharsets.UTF_8);
		return new byte[][] { new byte[0], text, noise, repeated };
	}

	/**
	 * Check both decoders against the original bytes. Also move the stream inside a larger
	 * array to check that neighboring bytes never affect the result.
	 * @param compressed output from the reference encoder
	 * @param expected original sample before compression
	 * @param description sample and encoder settings for failure messages
	 * @throws IOException if the reference decoder cannot read the stream
	 */
	private static void compare(byte[] compressed, byte[] expected, String description) throws IOException {
		try (BrotliInputStream google = new BrotliInputStream(new ByteArrayInputStream(compressed))) {
			if (!Arrays.equals(google.readAllBytes(), expected)) {
				throw new AssertionError("Google output differs for " + description);
			}
		}
		for (int offset : new int[] { 0, 1, 3, 7 }) {
			byte[] source = new byte[offset + compressed.length + 8];
			Arrays.fill(source, (byte) 0xFF);
			System.arraycopy(compressed, 0, source, offset, compressed.length);
			byte[] actual = BrotliDecoder.decompress(source, offset, compressed.length, expected.length);
			if (!Arrays.equals(actual, expected)) {
				throw new AssertionError("Pembana output differs at offset " + offset + " for " + description);
			}
		}
	}

}
