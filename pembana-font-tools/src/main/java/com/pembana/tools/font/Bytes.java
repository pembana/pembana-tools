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
 * Read a region of a font without copying its bytes. Each region starts at position
 * zero, and a read that crosses its boundaries raises an {@link IllegalArgumentException}.
 * Numbers are big-endian, meaning the most significant byte comes first.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Bytes {

	/** The original bytes shared by this view and any smaller views taken from it. */
	private final byte[] data;

	/** Index in the original array that corresponds to position zero in this view. */
	private final int start;

	/** Number of bytes a reader can access through this view. */
	private final int length;

	/** The enclosing table, or null for reads from a file header or directory. */
	private final @Nullable String tableTag;

	/** Start of the file or table, shared by nested views for reporting locations. */
	private final int origin;


	/**
	 * Make the entire array available for reading without copying it.
	 * @param data font data
	 */
	Bytes(byte[] data) {
		this(data, 0, data.length, null, 0);
	}

	/**
	 * Describe a region of the original array using positions relative to its start.
	 * @param data shared font data
	 * @param start first byte in the array to expose
	 * @param length number of bytes to expose
	 * @param tableTag enclosing table, or null for the file
	 * @param origin position of the enclosing table or file in the array
	 */
	private Bytes(byte[] data, int start, int length, @Nullable String tableTag, int origin) {
		this.data = data;
		this.start = start;
		this.length = length;
		this.tableTag = tableTag;
		this.origin = origin;
	}

	/**
	 * Start a table-relative address space, even when several tables share a decoded array.
	 * @param tag name of the table
	 * @return a view whose first byte has offset zero within the table
	 */
	Bytes asTable(String tag) {
		return new Bytes(this.data, this.start, this.length, tag, this.start);
	}

	/**
	 * Describe a failure relative to the enclosing table or source file.
	 * @param at position in this view
	 * @param message reason for rejecting the data
	 * @return a failure with the original location
	 */
	FontDataException invalid(int at, String message) {
		long offset = (long) this.start - this.origin + at;
		return new FontDataException(this.tableTag, (at >= 0 && offset <= Integer.MAX_VALUE) ? (int) offset : -1,
				message);
	}

	/**
	 * Report the size of this region.
	 * @return number of readable bytes
	 */
	int length() {
		return this.length;
	}

	/**
	 * Create a view extending to the end of this region.
	 * @param offset relative starting position
	 * @return the remaining data
	 */
	Bytes from(int offset) {
		return part(offset, this.length - offset);
	}

	/**
	 * Restrict reads to a smaller region, rejecting a range that crosses either boundary.
	 * @param offset first byte relative to this view
	 * @param size number of bytes to include
	 * @return a view sharing the same storage
	 */
	Bytes part(int offset, int size) {
		if (offset < 0 || size < 0 || offset > this.length - size) {
			throw invalid(offset, "Font data is cut off or the requested range is invalid");
		}
		return new Bytes(this.data, this.start + offset, size, this.tableTag, this.origin);
	}

	/**
	 * Follow a 16-bit offset relative to the start of this view.
	 * @param at position of the offset
	 * @return the target view, or null for a zero offset
	 */
	@Nullable Bytes ref16(int at) {
		int offset = u16(at);
		return (offset == 0) ? null : from(offset);
	}

	/**
	 * Follow a 32-bit offset relative to the start of this view.
	 * @param at position of the offset
	 * @return the target view, or null for a zero offset
	 */
	@Nullable Bytes ref32(int at) {
		int offset = u32(at);
		return (offset == 0) ? null : from(offset);
	}

	/**
	 * Follow a four-byte pointer to data that the font must supply.
	 * @param at position of the pointer in this view
	 * @return a view beginning at the referenced byte
	 */
	Bytes requiredRef32(int at) {
		Bytes result = ref32(at);
		if (result == null) {
			throw invalid(at, "Missing reference");
		}
		return result;
	}

	/**
	 * Read one byte as a nonnegative number.
	 * @param at byte position in this view
	 * @return a value from 0 to 255
	 */
	int u8(int at) {
		if (at < 0 || at >= this.length) {
			throw cutOff(at);
		}
		return this.data[this.start + at] & 0xFF;
	}

	/**
	 * Describe a read that would extend beyond this region.
	 * @param at starting position of the attempted read
	 * @return an exception identifying the attempted read
	 */
	private IllegalArgumentException cutOff(int at) {
		return invalid(at, "Font data is cut off");
	}

	/**
	 * Interpret the high bit of a byte as its sign.
	 * @param at byte position in this view
	 * @return a value from -128 to 127
	 */
	int i8(int at) {
		return (u8(at) ^ 0x80) - 0x80;
	}

	/**
	 * Read two bytes with the most significant byte first.
	 * @param at first byte in this view to read
	 * @return an unsigned 16-bit number
	 */
	int u16(int at) {
		if (at < 0 || at >= this.length - 1) {
			throw cutOff(at);
		}
		return (this.data[this.start + at] & 0xFF) << 8 | this.data[this.start + at + 1] & 0xFF;
	}

	/**
	 * Read a two-byte number that can represent negative distances.
	 * @param at first byte in this view to read
	 * @return a signed 16-bit number
	 */
	int i16(int at) {
		return (u16(at) ^ 0x8000) - 0x8000;
	}

	/**
	 * Combine three consecutive bytes into one nonnegative number.
	 * @param at first byte in this view to read
	 * @return an unsigned 24-bit number
	 */
	int u24(int at) {
		return u16(at) << 8 | u8(at + 2);
	}

	/**
	 * Combine four consecutive bytes, preserving the sign of the high byte.
	 * @param at first byte in this view to read
	 * @return a signed 32-bit number
	 */
	int i32(int at) {
		return u16(at) << 16 | u16(at + 2);
	}

	/**
	 * Read an unsigned 32-bit value that fits in a Java array index.
	 * @param at position of the value
	 * @return the nonnegative value
	 */
	int u32(int at) {
		int value = i32(at);
		if (value < 0) {
			throw invalid(at, "Number too large");
		}
		return value;
	}

	/**
	 * Read a big-endian unsigned value.
	 * @param at position of the first byte
	 * @param size width of the value in bytes
	 * @return the decoded value
	 */
	int unsigned(int at, int size) {
		int value = 0;
		for (int i = 0; i < size; i++) {
			value = value << 8 | u8(at + i);
		}
		return value;
	}

	/**
	 * Convert a signed 16.16 number, whose last 16 bits represent the fractional part.
	 * @param at position of the four-byte number
	 * @return the number including its fractional part
	 */
	double fixed(int at) {
		return i32(at) / 65536.0;
	}

	/**
	 * Read a signed two-byte number with 14 bits after the binary point.
	 * @param at position of the two-byte number
	 * @return the value including its fractional part
	 */
	double f2dot14(int at) {
		return i16(at) / 16384.0;
	}

	/**
	 * Read a four-character identifier such as {@code head}, preserving any spaces.
	 * @param at position of the first character
	 * @return the identifier as stored in the font
	 */
	String tag(int at) {
		String tag = "" + (char) u8(at) + (char) u8(at + 1) + (char) u8(at + 2) + (char) u8(at + 3);
		for (int i = 0; i < tag.length(); i++) {
			if (tag.charAt(i) < ' ' || tag.charAt(i) > '~') {
				throw invalid(at + i, "Invalid OpenType tag");
			}
		}
		return tag;
	}

	/**
	 * Write just the visible region, leaving the destination open.
	 * @param out destination for the bytes
	 * @throws java.io.IOException if the destination cannot accept the data
	 */
	void writeTo(java.io.OutputStream out) throws java.io.IOException {
		out.write(this.data, this.start, this.length);
	}

	/**
	 * Append this region directly to an in-memory buffer.
	 * @param out buffer that receives the bytes
	 */
	void writeTo(java.io.ByteArrayOutputStream out) {
		out.write(this.data, this.start, this.length);
	}

	/**
	 * Copy the visible bytes so the caller can edit them independently.
	 * @param target destination array
	 * @param at index of the first byte to replace
	 */
	void copyTo(byte[] target, int at) {
		System.arraycopy(this.data, this.start, target, at, this.length);
	}

}
