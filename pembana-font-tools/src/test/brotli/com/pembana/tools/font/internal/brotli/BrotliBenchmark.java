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
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/**
 * Measure a single bounded decode, including allocation of the output array.
 * Validate the result before timing and keep file access out of the benchmark.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class BrotliBenchmark {

	/** The two bundled Figtree fixtures or an external .br path with matching .raw bytes. */
	@Param({ "Figtree-Variable", "Figtree-Italic-Variable" })
	public String input;

	/**
	 * Compressed bytes loaded before timing begins, excluding any WOFF2 header and directory.
	 */
	private byte[] source;

	/** Expected number of decoded bytes for the selected input. */
	private int size;


	/** Load and validate the compressed table stream once per trial. */
	@Setup
	public void setup() throws IOException, NoSuchAlgorithmException {
		if (this.input.endsWith(".br")) {
			this.source = Files.readAllBytes(Path.of(this.input));
			byte[] expected = Files.readAllBytes(Path.of(this.input.substring(0, this.input.length() - 3) + ".raw"));
			this.size = expected.length;
			if (!Arrays.equals(decode(), expected)) {
				throw new IOException("Output mismatch for " + this.input);
			}
			return;
		}
		// Both bundled files have a 48-byte WOFF2 header and a 65-byte table directory.
		byte[] font = Files.readAllBytes(Path.of("src/test/resources/fixtures/figtree", this.input + ".woff2"));
		int length = ByteBuffer.wrap(font).getInt(20);
		this.source = Arrays.copyOfRange(font, 113, 113 + length);
		boolean italic = this.input.equals("Figtree-Italic-Variable");
		this.size = (italic ? 58630 : 58482);
		String expected = (italic ? "e422815d87bcb0756ee923c597f9e23a25f0f98ce16d964816c64f3b2c3221a7"
				: "b72c89491ee82f50e1dbd0aca3f610a95844e6fa76c3980fd1025b4257145dd0");
		byte[] digest = MessageDigest.getInstance("SHA-256").digest(decode());
		if (!HexFormat.of().formatHex(digest).equals(expected)) {
			throw new IOException("Unexpected Figtree tables for " + this.input);
		}
	}

	/** Return the new array to JMH so the JVM must retain the work. */
	@Benchmark
	public byte[] decode() {
		return BrotliDecoder.decompress(this.source, 0, this.source.length, this.size);
	}

}
