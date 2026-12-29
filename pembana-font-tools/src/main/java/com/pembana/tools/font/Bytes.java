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
 * Read a bounded view of big-endian font data. Access outside the view
 * raises an {@link IllegalArgumentException}.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Bytes {

	private final byte[] data;

	private final int start;

	private final int length;


	Bytes(byte[] data) {
		this(data, 0, data.length);
	}

	private Bytes(byte[] data, int start, int length) {
		this.data = data;
		this.start = start;
		this.length = length;
	}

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

	Bytes part(int offset, int size) {
		if (offset < 0 || size < 0 || offset > this.length - size) {
			throw new IllegalArgumentException(
					"font is cut off: " + size + " bytes at " + offset + " of " + this.length);
		}
		return new Bytes(this.data, this.start + offset, size);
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

	Bytes requiredRef32(int at) {
		Bytes result = ref32(at);
		if (result == null) {
			throw new IllegalArgumentException("Missing reference at " + at);
		}
		return result;
	}

	int u8(int at) {
		if (at < 0 || at >= this.length) {
			throw cutOff(at);
		}
		return this.data[this.start + at] & 0xFF;
	}

	private IllegalArgumentException cutOff(int at) {
		return new IllegalArgumentException("font is cut off: byte " + at + " of " + this.length);
	}

	int i8(int at) {
		return (u8(at) ^ 0x80) - 0x80;
	}

	int u16(int at) {
		if (at < 0 || at >= this.length - 1) {
			throw cutOff(at);
		}
		return (this.data[this.start + at] & 0xFF) << 8 | this.data[this.start + at + 1] & 0xFF;
	}

	int i16(int at) {
		return (u16(at) ^ 0x8000) - 0x8000;
	}

	int u24(int at) {
		return u16(at) << 8 | u8(at + 2);
	}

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
			throw new IllegalArgumentException("number too large at byte " + at);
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

	double fixed(int at) {
		return i32(at) / 65536.0;
	}

	double f2dot14(int at) {
		return i16(at) / 16384.0;
	}

	String tag(int at) {
		return "" + (char) u8(at) + (char) u8(at + 1) + (char) u8(at + 2) + (char) u8(at + 3);
	}

	void writeTo(java.io.OutputStream out) throws java.io.IOException {
		out.write(this.data, this.start, this.length);
	}

	void writeTo(java.io.ByteArrayOutputStream out) {
		out.write(this.data, this.start, this.length);
	}

	void copyTo(byte[] target, int at) {
		System.arraycopy(this.data, this.start, target, at, this.length);
	}

}
