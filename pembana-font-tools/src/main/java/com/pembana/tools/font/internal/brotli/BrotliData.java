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
/*
 * Adapted from Calpano/font-engine at e4ee0022ce7b4ff0bed58d8826c2c30843e64890.
 * Copyright (c) 2026 Max Völkel. Distributed under the MIT License.
 * See META-INF/notices/LICENSE-font-engine and the accompanying notices.
 */

package com.pembana.tools.font.internal.brotli;

/**
 * RFC 7932 tables generated from Google Brotli 1.1.0. Transform indices follow the RFC order.
 * Copyright (c) 2009, 2010, 2013-2016 by the Brotli Authors.
 * See the MIT license in {@code META-INF/notices/brotli.txt}.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class BrotliData {

	/**
	 * Prefix index, word operation and suffix index for each of the 121 transforms.
	 */
	private static final byte[] TRANSFORMS = {
			49, 0, 49, 49, 0, 0, 0, 0, 0, 49, 12, 49, 49, 10, 0, 49, 0, 47, // 0-5
			0, 0, 49, 4, 0, 0, 49, 0, 3, 49, 10, 49, 49, 0, 6, 49, 13, 49, // 6-11
			49, 1, 49, 1, 0, 0, 49, 0, 1, 0, 10, 0, 49, 0, 7, 49, 0, 9, // 12-17
			48, 0, 0, 49, 0, 8, 49, 0, 5, 49, 0, 10, 49, 0, 11, 49, 3, 49, // 18-23
			49, 0, 13, 49, 0, 14, 49, 14, 49, 49, 2, 49, 49, 0, 15, 49, 0, 16, // 24-29
			0, 10, 49, 49, 0, 12, 5, 0, 49, 0, 0, 1, 49, 15, 49, 49, 0, 18, // 30-35
			49, 0, 17, 49, 0, 19, 49, 0, 20, 49, 16, 49, 49, 17, 49, 47, 0, 49, // 36-41
			49, 4, 49, 49, 0, 22, 49, 11, 49, 49, 0, 23, 49, 0, 24, 49, 0, 25, // 42-47
			49, 7, 49, 49, 1, 26, 49, 0, 27, 49, 0, 28, 0, 0, 12, 49, 0, 29, // 48-53
			49, 20, 49, 49, 18, 49, 49, 6, 49, 49, 0, 21, 49, 10, 1, 49, 8, 49, // 54-59
			49, 0, 31, 49, 0, 32, 47, 0, 3, 49, 5, 49, 49, 9, 49, 0, 10, 1, // 60-65
			49, 10, 8, 5, 0, 21, 49, 11, 0, 49, 10, 10, 49, 0, 30, 0, 0, 5, // 66-71
			35, 0, 49, 47, 0, 2, 49, 10, 17, 49, 0, 36, 49, 0, 33, 5, 0, 0, // 72-77
			49, 10, 21, 49, 10, 5, 49, 0, 37, 0, 0, 30, 49, 0, 38, 0, 11, 0, // 78-83
			49, 0, 39, 0, 11, 49, 49, 0, 34, 49, 11, 8, 49, 10, 12, 0, 0, 21, // 84-89
			49, 0, 40, 0, 10, 12, 49, 0, 41, 49, 0, 42, 49, 11, 17, 49, 0, 43, // 90-95
			0, 10, 5, 49, 11, 10, 0, 0, 34, 49, 10, 33, 49, 0, 44, 49, 11, 5, // 96-101
			45, 0, 49, 0, 0, 33, 49, 10, 30, 49, 11, 30, 49, 0, 46, 49, 11, 1, // 102-107
			49, 10, 34, 0, 10, 33, 0, 11, 30, 0, 11, 1, 49, 11, 33, 49, 11, 21, // 108-113
			49, 11, 12, 0, 11, 5, 49, 11, 34, 0, 11, 12, 0, 10, 30, 0, 11, 34, // 114-119
			0, 10, 34 };

	/**
	 * The context in text for the byte before, and from 256 on, for the one before that.
	 */
	static final String TEXT_CONTEXT =
			"\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0004\u0004\u0000" +
			"\u0000\u0004\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000" +
			"\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0008\u000c\u0010\u000c" +
			"\u000c\u0014\u000c\u0010\u0018\u001c\u000c\u000c \u000c$\u000c,,,,,,,,,,  " +
			"\u0018(\u001c\u000c\u000c04440444044444044444044444\u0018\u000c\u001c\u000c" +
			"\u000c\u000c8<<<8<<<8<<<<<8<<<<<8<<<<<\u0018\u000c\u001c\u000c\u0000\u0000" +
			"\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000" +
			"\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000" +
			"\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000" +
			"\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000" +
			"\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000\u0001\u0000" +
			"\u0001\u0000\u0001\u0002\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0002" +
			"\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0002" +
			"\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0002" +
			"\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0002" +
			"\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0002" +
			"\u0003\u0002\u0003\u0002\u0003\u0002\u0003\u0000\u0000\u0000\u0000\u0000" +
			"\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000" +
			"\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000" +
			"\u0000\u0000\u0000\u0000\u0001\u0001\u0001\u0001\u0001\u0001\u0001\u0001" +
			"\u0001\u0001\u0001\u0001\u0001\u0001\u0001\u0002\u0002\u0002\u0002\u0002" +
			"\u0002\u0002\u0002\u0002\u0002\u0001\u0001\u0001\u0001\u0001\u0001\u0001" +
			"\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002" +
			"\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002" +
			"\u0002\u0002\u0001\u0001\u0001\u0001\u0001\u0001\u0003\u0003\u0003\u0003" +
			"\u0003\u0003\u0003\u0003\u0003\u0003\u0003\u0003\u0003\u0003\u0003\u0003" +
			"\u0003\u0003\u0003\u0003\u0003\u0003\u0003\u0003\u0003\u0003\u0001\u0001" +
			"\u0001\u0001\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000" +
			"\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000" +
			"\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000" +
			"\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000" +
			"\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000" +
			"\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000" +
			"\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000" +
			"\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000" +
			"\u0000\u0000\u0000\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002" +
			"\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002" +
			"\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002\u0002";

	/** A non-breaking space encoded as two UTF-8 bytes (C2 A0), one byte per character. */
	private static final String NON_BREAKING_SPACE = "\302\240";

	/** Short pieces of text that the decoder can add before or after a dictionary word. */
	static final String[] AFFIXES = { " ", ", ", " of the ", " of ", "s ", ".", " and ", " in ", "\"", " to ", "\">",
			"\n", ". ", "]", " for ", " a ", " that ", "'", " with ", " from ", " by ", "(", ". The ", " on ", " as ",
			" is ", "ing ", "\n\t", ":", "ed ", "=\"", " at ", "ly ", ",", "='", ".com/", ". This ", " not ", "er ",
			"al ", "ful ", "ive ", "less ", "est ", "ize ", NON_BREAKING_SPACE, "ous ", " the ", "e ", "" };


	/** Keep the shared lookup tables together without creating a copy per decoder. */
	private BrotliData() {
	}

	/**
	 * Count the available ways to modify a dictionary word.
	 * @return number of prefix, operation and suffix combinations
	 */
	static int transformCount() {
		return TRANSFORMS.length / 3;
	}

	/**
	 * Find the text to add before a dictionary word.
	 * @param transform transformation number from the stream
	 * @return index in {@link #AFFIXES} of the leading text
	 */
	static int prefix(int transform) {
		return TRANSFORMS[3 * transform];
	}

	/**
	 * Find how the word itself changes, for example by removing letters or changing case.
	 * @param transform transformation number from the stream
	 * @return operation number for the word
	 */
	static int operation(int transform) {
		return TRANSFORMS[3 * transform + 1];
	}

	/**
	 * Find the text to add after a dictionary word.
	 * @param transform transformation number from the stream
	 * @return index in {@link #AFFIXES} of the trailing text
	 */
	static int suffix(int transform) {
		return TRANSFORMS[3 * transform + 2];
	}

}
