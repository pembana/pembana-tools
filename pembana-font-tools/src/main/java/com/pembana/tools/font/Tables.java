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

import java.util.HashMap;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * Bounded table views. The decoder populates the directory before publishing a prepared
 * font.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Tables {

	private final Map<String, Bytes> byTag = new HashMap<>();


	Tables(int flavor) {
		if (flavor != 0x10000 && flavor != 0x74727565 && flavor != 0x4f54544f) {
			throw new IllegalArgumentException("Expected a single OpenType font");
		}
	}

	Tables(byte[] source) {
		this(source, FontLimits.DEFAULT, false);
	}

	Tables(byte[] source, FontLimits limits, boolean snapshot) {
		this(new Bytes(source).i32(0));
		limits.checkDecoded(source.length);
		Bytes in = new Bytes(source);
		int count = in.u16(4);
		Bytes directory = in.part(12, 16 * count);
		// Overlapping ranges can claim more table data than the whole file.
		long total = 0;
		for (int i = 0; i < count; i++) {
			total += directory.u32(16 * i + 12);
		}
		limits.checkDecoded(total);
		if (snapshot) {
			in = new Bytes(source.clone());
		}
		for (int i = 0; i < count; i++) {
			int at = 12 + 16 * i;
			String tag = in.tag(at);
			Bytes data = in.part(in.u32(at + 8), in.u32(at + 12));
			add(tag, data);
		}
	}

	void add(String tag, Bytes data) {
		if (this.byTag.putIfAbsent(tag, data) != null) {
			throw new IllegalArgumentException("Duplicate table " + tag);
		}
	}

	void replace(String tag, byte[] data) {
		if (this.byTag.replace(tag, new Bytes(data)) == null) {
			throw new IllegalArgumentException("Missing table " + tag);
		}
	}

	/**
	 * Look up a nonempty table.
	 * @param tag the four-character table tag
	 * @return the table, or null if absent or empty
	 */
	@Nullable Bytes get(String tag) {
		Bytes table = this.byTag.get(tag);
		return (table == null || table.length() == 0) ? null : table;
	}

	/**
	 * Check the directory for a table, including empty entries.
	 * @param tag the four-character table tag
	 * @return whether the directory contains the tag
	 */
	boolean has(String tag) {
		return this.byTag.containsKey(tag);
	}

	/**
	 * Require a directory entry even when its table is empty.
	 * @param tag the four-character table tag
	 * @return a view of the table, possibly empty
	 */
	Bytes entry(String tag) {
		Bytes data = this.byTag.get(tag);
		if (data == null) {
			throw new IllegalArgumentException("Missing table " + tag);
		}
		return data;
	}

	byte[] copy(String tag) {
		Bytes data = entry(tag);
		byte[] bytes = new byte[data.length()];
		data.copyTo(bytes, 0);
		return bytes;
	}

	Bytes need(String tag) {
		Bytes table = get(tag);
		if (table == null) {
			throw new IllegalArgumentException("font has no table '" + tag + "'");
		}
		return table;
	}

}
