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

package org.pembana.tools.font.example;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

import org.pembana.tools.font.StaticFont;
import com.sun.management.ThreadMXBean;

/**
 * Compare elapsed time and allocation for four in-memory conversions.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
public final class MeasureFigtree {

	/** Reports median conversion time and memory allocated for four faces. */
	private static final System.Logger logger = System.getLogger(MeasureFigtree.class.getName());

	/** Figtree's regular weight for the upright and italic examples. */
	private static final Map<String, Integer> REGULAR = Map.of("wght", 400);

	/** Figtree's bold weight for the upright and italic examples. */
	private static final Map<String, Integer> BOLD = Map.of("wght", 700);

	/**
	 * Most recent batch of fonts. Replacing this volatile reference on each pass keeps the
	 * runtime compiler from discarding the work being timed.
	 */
	@SuppressWarnings({ "java:S1068", "java:S3077", "java:S1450" })
	private static volatile byte[][] results;


	/** Run the measurement from the command line without creating a benchmark object. */
	private MeasureFigtree() {
	}

	/**
	 * Measure elapsed time and thread allocation for two weights of each source font.
	 * @param args the mode (single or reuse) and the directory with both input files
	 * @throws IOException if reading or converting a font fails
	 */
	public static void main(String[] args) throws IOException {
		if (args.length != 2 || !("single".equals(args[0]) || "reuse".equals(args[0]))) {
			throw new IllegalArgumentException("Pass single or reuse and the Figtree directory");
		}
		Path directory = Path.of(args[1]);
		byte[][] inputs = {
				Files.readAllBytes(directory.resolve("Figtree-Variable.woff2")),
				Files.readAllBytes(directory.resolve("Figtree-Italic-Variable.woff2"))
		};
		boolean reuse = "reuse".equals(args[0]);
		if (reuse && !Arrays.deepEquals(convert(inputs, false), convert(inputs, true))) {
			throw new AssertionError("Results differ between APIs");
		}
		ThreadMXBean allocation = (ManagementFactory.getThreadMXBean() instanceof ThreadMXBean bean &&
				bean.isThreadAllocatedMemorySupported() && bean.isThreadAllocatedMemoryEnabled() ? bean : null);
		int rounds = 11;
		int batches = 8;
		double[] times = new double[rounds];
		double[] bytes = new double[rounds];
		for (int i = 0; i < 60; i++) {
			results = convert(inputs, reuse);
		}
		for (int round = 0; round < rounds; round++) {
			long startBytes = (allocation != null ? allocation.getCurrentThreadAllocatedBytes() : 0);
			long startTime = System.nanoTime();
			for (int i = 0; i < batches; i++) {
				results = convert(inputs, reuse);
			}
			times[round] = (System.nanoTime() - startTime) * 1e-6 / batches;
			bytes[round] = (allocation != null ?
					(allocation.getCurrentThreadAllocatedBytes() - startBytes) / 1048576.0 / batches : Double.NaN);
		}
		Arrays.sort(times);
		Arrays.sort(bytes);
		logger.log(System.Logger.Level.INFO, () -> String.format(Locale.ROOT,
				"%s %.3f ms %.3f MiB allocated per four faces", args[0], times[rounds / 2], bytes[rounds / 2]));
	}

	/**
	 * Compare fresh conversions with reusing each source for two weights.
	 * @param sources upright and italic variable fonts in that order
	 * @param reuse whether to decode each source just once for both weights
	 * @return regular, bold, italic and bold italic font bytes
	 * @throws IOException if the glyph data cannot be written
	 */
	private static byte[][] convert(byte[][] sources, boolean reuse) throws IOException {
		byte[][] fonts = new byte[4][];
		int position = 0;
		for (byte[] source : sources) {
			if (reuse) {
				StaticFont prepared = StaticFont.prepare(source);
				fonts[position++] = prepared.instantiate(REGULAR);
				fonts[position++] = prepared.instantiate(BOLD);
			}
			else {
				fonts[position++] = StaticFont.instantiate(source, REGULAR);
				fonts[position++] = StaticFont.instantiate(source, BOLD);
			}
		}
		return fonts;
	}

}
