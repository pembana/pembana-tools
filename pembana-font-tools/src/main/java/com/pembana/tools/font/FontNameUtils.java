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

package com.pembana.tools.font;

import org.jspecify.annotations.Nullable;

/**
 * Resolve localized text in the OpenType {@code name} table.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
abstract class FontNameUtils {

	/** Windows language identifier for US English in a font's name table. */
	private static final int ENGLISH = 0x409;


	/** Keep name lookup available only through the static helpers. */
	private FontNameUtils() {
	}

	/**
	 * Look up a name, preferring English when available.
	 * @param table the naming table
	 * @param id the OpenType name identifier
	 * @return the name, or null if absent
	 */
	static @Nullable String find(Bytes table, int id) {
		String found = null;
		int best = 0;
		int n = table.u16(2);
		int texts = table.u16(4);
		for (int i = 0; i < n; i++) {
			int offset = 6 + 12 * i;
			int platform = table.u16(offset);
			int rank = rank(platform, table.u16(offset + 4));
			if (table.u16(offset + 6) == id && rank > best) {
				String text = text(table.part(texts + table.u16(offset + 10), table.u16(offset + 8)), platform != 1);
				if (!text.isEmpty()) {
					best = rank;
					found = text;
				}
			}
		}
		return found;
	}

	/**
	 * Choose between translations of the same name, giving US English on Windows first choice.
	 * @param platform platform identifier from the name record
	 * @param language language identifier on that platform
	 * @return a higher score for a preferred name, or zero to ignore the record
	 */
	private static int rank(int platform, int language) {
		return switch (platform) {
			case 3 -> (language == ENGLISH) ? 4 : 2;
			case 0 -> 3;
			case 1 -> (language == 0) ? 1 : 0;
			default -> 0;
		};
	}

	/**
	 * Decode a Unicode name or the ASCII subset of a Macintosh name.
	 * @param in the encoded string
	 * @param wide whether characters use two bytes
	 * @return the decoded name
	 */
	private static String text(Bytes in, boolean wide) {
		StringBuilder builder = new StringBuilder();
		for (int i = 0; i + (wide ? 2 : 1) <= in.length(); i += (wide ? 2 : 1)) {
			int c = wide ? in.u16(i) : in.u8(i);
			builder.append((wide || c < 128) ? (char) c : '?');
		}
		return builder.toString();
	}

}
