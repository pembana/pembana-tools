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

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.TreeMap;

/**
 * Command line example. StaticFont itself has no dependency on Java2D.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
public final class Convert {

	/** Reports command usage and the location and size of the finished font. */
	private static final System.Logger logger = System.getLogger(Convert.class.getName());


	/** Keep the command-line entry point independent of any converter instance. */
	private Convert() {
	}

	/**
	 * Run the command line converter.
	 * @param args input file, output file, optional coordinates, advance policy and byte limits
	 * @throws Exception if conversion or file access fails
	 */
	public static void main(String[] args) throws Exception {
		if (args.length < 2) {
			logger.log(System.Logger.Level.ERROR,
					"java -jar pembana-font-tools-VERSION.jar input.woff2 output.ttf wght=700 [--hvar] " +
							"[--max-input-bytes=N] [--max-decoded-bytes=N]");
			System.exit(2);
		}
		Path input = Path.of(args[0]);
		TreeMap<String, Double> axes = new TreeMap<>();
		StaticFont.Advances advances = StaticFont.Advances.STATIC;
		int maxInput = FontLimits.DEFAULT.maxInputBytes();
		int maxDecoded = FontLimits.DEFAULT.maxDecodedBytes();
		for (int i = 2; i < args.length; i++) {
			if ("--hvar".equals(args[i])) {
				advances = StaticFont.Advances.HVAR;
				continue;
			}
			String[] kv = args[i].split("=", 2);
			if (kv.length != 2) {
				throw new IllegalArgumentException("Expected one value per axis, e.g. wght=700");
			}
			if ("--max-input-bytes".equals(kv[0])) {
				maxInput = Integer.parseInt(kv[1]);
			}
			else if ("--max-decoded-bytes".equals(kv[0])) {
				maxDecoded = Integer.parseInt(kv[1]);
			}
			else if (axes.putIfAbsent(kv[0], Double.valueOf(kv[1])) != null) {
				throw new IllegalArgumentException("Duplicate axis " + kv[0]);
			}
		}
		FontLimits limits = new FontLimits(maxInput, maxDecoded);
		byte[] result;
		try {
			result = StaticFont.prepare(input, limits).instantiate(axes, advances);
		}
		catch (FontFormatException ex) {
			logger.log(System.Logger.Level.ERROR, "Cannot convert " + input + ". " + ex.getMessage());
			System.exit(1);
			return;
		}
		Path target = Path.of(args[1]);
		Files.write(target, result, StandardOpenOption.CREATE_NEW);
		logger.log(System.Logger.Level.INFO, () -> "Wrote " + target + " (" + result.length + " bytes)");
	}

}
