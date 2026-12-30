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
 * Look up a font's named sections, called tables. Each four-character name identifies
 * a particular kind of data. For example, {@code cmap} maps characters to glyphs and
 * {@code name} holds text such as the family name. Each view limits reads to one table.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Tables {

	/** Font sections indexed by their four-character names, such as {@code head}. */
	private final Map<String, Bytes> byTag = new HashMap<>();


	/**
	 * Check the format of a single font before starting an empty table directory.
	 * @param flavor format identifier from the font header
	 * @param offset location of that identifier within the file
	 */
	Tables(int flavor, int offset) {
		if (flavor != 0x10000 && flavor != 0x74727565 && flavor != 0x4f54544f) {
			throw new FontDataException(null, offset, "Expected a single OpenType font");
		}
	}

	/**
	 * Index an uncompressed font in place using the default size limits.
	 * @param source complete TTF or OTF file
	 */
	Tables(byte[] source) {
		this(source, FontLimits.DEFAULT, false);
	}

	/**
	 * Read the directory and check the combined length of the tables before making any copy.
	 * Overlapping entries count separately.
	 * @param source complete TTF or OTF file
	 * @param limits byte limits for the font and its tables
	 * @param snapshot whether to keep a private copy for later use
	 */
	Tables(byte[] source, FontLimits limits, boolean snapshot) {
		this(new Bytes(source).i32(0), 0);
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

	/**
	 * Register a table and reject a second entry with the same name.
	 * @param tag four-character table name
	 * @param data table contents
	 */
	void add(String tag, Bytes data) {
		if (this.byTag.putIfAbsent(tag, data.asTable(tag)) != null) {
			throw new FontDataException(tag, -1, "Duplicate table");
		}
	}

	/**
	 * Substitute rebuilt bytes for an existing table.
	 * @param tag name of the table to update
	 * @param data replacement contents
	 */
	void replace(String tag, byte[] data) {
		if (this.byTag.replace(tag, new Bytes(data).asTable(tag)) == null) {
			throw new FontDataException(tag, -1, "Missing table");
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
			throw new FontDataException(tag, -1, "Missing table");
		}
		return data;
	}

	/**
	 * Make an editable copy without changing the original table.
	 * @param tag name of an existing table
	 * @return an independent array containing the table bytes
	 */
	byte[] copy(String tag) {
		Bytes data = entry(tag);
		byte[] bytes = new byte[data.length()];
		data.copyTo(bytes, 0);
		return bytes;
	}

	/**
	 * Look up a required table, rejecting missing or empty entries.
	 * @param tag four-character table name
	 * @return the nonempty table
	 */
	Bytes need(String tag) {
		Bytes table = get(tag);
		if (table == null) {
			throw new FontDataException(tag, -1, "Missing or empty required table");
		}
		return table;
	}

}
