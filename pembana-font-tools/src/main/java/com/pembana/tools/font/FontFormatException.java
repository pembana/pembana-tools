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

import java.io.Serial;
import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;

import org.jspecify.annotations.Nullable;

/**
 * A malformed or unsupported font prevented preparation or conversion.
 * Existing handlers for {@link IllegalArgumentException} also catch this exception.
 * Catch it first to distinguish font data from invalid caller arguments.
 * Check both font preparation and {@link StaticFont.StyleBuilder#build()},
 * since some glyph data is read only during export.
 *
 * <p>The message describes the operation and any known location. The original
 * failure is available from {@link #getCause()}. The exception does not retain
 * the source byte array.
 *
 * @author Gunnar Hillert
 * @since 1.0
 * @see StaticFont
 */
public final class FontFormatException extends IllegalArgumentException {

	@Serial
	private static final long serialVersionUID = 1L;

	/** Operation that detected the malformed or unsupported data. */
	private final Stage stage;

	/** Four-character identifier of the affected table, if known. */
	private final @Nullable String tableTag;

	/** Zero-based position in the table or file, or -1 when unavailable. */
	private final int byteOffset;


	FontFormatException(Stage stage, @Nullable String tableTag, int byteOffset, String detail,
			RuntimeException cause) {
		super("Invalid font during " + stage.description + ((tableTag != null) ? " in table '" + tableTag + "'" : "") +
				((byteOffset >= 0) ? " at byte " + byteOffset : "") + ". " + detail, cause);
		this.stage = stage;
		this.tableTag = tableTag;
		this.byteOffset = byteOffset;
	}

	/**
	 * Translate parser rejections and invalid structural reads at a font processing boundary.
	 * Preserve more specific locations from nested readers and pass unrelated failures through.
	 * @param stage operation being performed
	 * @param tag fallback table name, or null if unknown
	 * @param cause original exception
	 * @return a format error or the original unrelated failure
	 */
	static RuntimeException at(Stage stage, @Nullable String tag, RuntimeException cause) {
		if (cause instanceof FontFormatException || cause instanceof FontLimits.Exceeded) {
			return cause;
		}
		if (cause instanceof FontDataException data && data.getMessage() != null) {
			return new FontFormatException(stage, (data.tag != null) ? data.tag : tag, data.offset,
					data.getMessage(), cause);
		}
		// Only our explicit validation messages are safe to show. A number parser, for
		// example, can include the entire input token in its exception message.
		if (cause.getClass() == IllegalArgumentException.class && cause.getMessage() != null) {
			return new FontFormatException(stage, tag, -1, cause.getMessage(), cause);
		}
		if (cause instanceof IllegalArgumentException || cause instanceof IndexOutOfBoundsException ||
				cause instanceof NegativeArraySizeException || cause instanceof ArithmeticException ||
				cause instanceof BufferUnderflowException || cause instanceof BufferOverflowException) {
			return new FontFormatException(stage, tag, -1, "Invalid or truncated font structure", cause);
		}
		return cause;
	}

	/**
	 * Return the operation that detected the problem.
	 * @return the failing stage
	 */
	public Stage getStage() {
		return this.stage;
	}

	/**
	 * Return the four-character OpenType table tag, including any trailing spaces.
	 * @return the table tag, or {@code null} when no table could be identified
	 */
	public @Nullable String getTableTag() {
		return this.tableTag;
	}

	/**
	 * Return the zero-based position of the relevant field or attempted read.
	 * Positions are relative to the table when a tag is present, otherwise to the source file.
	 * @return byte offset, or {@code -1} if unknown
	 */
	public int getByteOffset() {
		return this.byteOffset;
	}


	/**
	 * The stage at which a font problem was detected.
	 *
	 * @author Gunnar Hillert
	 */
	public enum Stage {

		/** Reading the WOFF2 container, decompressing or restoring tables. */
		WOFF2("WOFF2 decoding"),

		/** Reading a single OpenType header, directory or outline format. */
		SFNT("SFNT loading"),

		/** Reading variation axis definitions. */
		VARIATIONS("variation axis loading"),

		/** Resolving and writing a static face, including its outlines and metrics. */
		INSTANTIATION("instantiation");

		/** Human-readable label used in diagnostics. */
		private final String description;

		Stage(String description) {
			this.description = description;
		}

	}

}
