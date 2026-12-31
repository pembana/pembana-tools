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

import java.io.Serial;

/**
 * Inclusive byte limits for loading a single font. For TTF and OTF, the decoded
 * limit applies to the file and the sum of its table lengths. For WOFF2, it applies
 * separately to the declared SFNT size, the original table directory and data,
 * the Brotli output and the restored tables. These limits do not bound total
 * heap usage, conversion time or the size of the exported face.
 *
 * <p>Pass limits to {@link StaticFont#prepare(byte[], FontLimits)} once, then
 * use {@link StaticFont#style()} for each face you want to build.
 *
 * @author Gunnar Hillert
 * @since 1.0
 * @param maxInputBytes maximum source array length in bytes
 * @param maxDecodedBytes maximum decoded font size in bytes
 * @see StaticFont.StyleBuilder#build()
 */
public record FontLimits(int maxInputBytes, int maxDecodedBytes) {

	/** Allow up to 64 MiB of input and 128 MiB of decoded data by default. */
	public static final FontLimits DEFAULT = new FontLimits(64 * 1024 * 1024, 128 * 1024 * 1024);


	/**
	 * Create limits for one-shot or reusable font loading.
	 * @throws IllegalArgumentException if either limit is zero or negative
	 */
	public FontLimits {
		if (maxInputBytes <= 0 || maxDecodedBytes <= 0) {
			throw new IllegalArgumentException("Font byte limits must be positive");
		}
	}

	/**
	 * Reject a source file that exceeds the input budget.
	 * @param size number of bytes in the source file
	 */
	void checkInput(long size) {
		if (size > this.maxInputBytes) {
			throw new IllegalArgumentException("Font input exceeds " + this.maxInputBytes + " bytes");
		}
	}

	/**
	 * Reject a font or intermediate result that exceeds the decoded size budget.
	 * @param size number of bytes needed after decoding
	 */
	void checkDecoded(long size) {
		if (size > this.maxDecodedBytes) {
			throw new Exceeded("Decoded font exceeds " + this.maxDecodedBytes + " bytes");
		}
	}


	/**
	 * Keep configured loading limits distinct from malformed font data inside a decoder.
	 *
	 * @author Gunnar Hillert
	 */
	static final class Exceeded extends IllegalArgumentException {

		@Serial
		private static final long serialVersionUID = 1L;

		Exceeded(String message) {
			super(message);
		}

	}

}
