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

package org.pembana.tools.font;

/**
 * Sequential cursor over a bounded view of the decoded font.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Stream {

	/** Region of the font this reader can consume. */
	private final Bytes data;

	/** Position of the next unread byte, measured from the start of the region. */
	private int at;


	/**
	 * Start reading at the beginning of the file.
	 * @param data complete WOFF2 file
	 */
	Stream(byte[] data) {
		this(new Bytes(data));
	}

	/**
	 * Start a new reader at the beginning of a specific region.
	 * @param data bytes available to this reader
	 */
	Stream(Bytes data) {
		this.data = data;
	}

	/**
	 * Check that a read will fit without moving the reader.
	 * @param n number of bytes needed
	 * @return current position if the bytes are available
	 */
	int at(int n) {
		if (n < 0 || n > this.data.length() - this.at) {
			throw this.data.invalid(this.at, "Truncated WOFF2");
		}
		return this.at;
	}

	/**
	 * Move past bytes that the decoder does not need.
	 * @param n number of bytes to skip
	 * @return this reader at the new position
	 */
	Stream skip(int n) {
		this.at = at(n) + n;
		return this;
	}

	/**
	 * Reserve the next bytes for a separate reader and move past them.
	 * @param n length of the region in bytes
	 * @return an independent reader limited to that region
	 */
	Stream take(int n) {
		Stream result = new Stream(this.data.part(this.at, n));
		this.at += n;
		return result;
	}

	/**
	 * Move forward while remembering where the next read starts.
	 * @param size number of bytes consumed by the read
	 * @return position before the move
	 */
	private int advance(int size) {
		int previous = this.at;
		this.at += size;
		return previous;
	}

	/**
	 * Consume one byte.
	 * @return a number from 0 to 255
	 */
	int u8() {
		return this.data.u8(this.at++);
	}

	/**
	 * Consume a two-byte unsigned number.
	 * @return a number from 0 to 65535
	 */
	int u16() {
		return this.data.u16(advance(2));
	}

	/**
	 * Consume a two-byte signed number.
	 * @return a number from -32768 to 32767
	 */
	int i16() {
		return this.data.i16(advance(2));
	}

	/**
	 * Consume a four-byte signed number.
	 * @return the decoded integer
	 */
	int i32() {
		return this.data.i32(advance(4));
	}

	/**
	 * Read a four-byte length, rejecting values too large for a Java array index.
	 * @return the nonnegative length
	 */
	int size() {
		return this.data.u32(advance(4));
	}

	/**
	 * Consume a four-character table name such as {@code glyf}.
	 * @return the table identifier
	 */
	String tag() {
		return this.data.tag(advance(4));
	}

	/**
	 * Read a WOFF2 UIntBase128 number, using seven bits per byte for the value.
	 * @return the decoded value
	 */
	int base128() {
		int value = 0;
		for (int i = 0; i < 5; i++) {
			int b = u8();
			if ((i == 0 && b == 0x80) || value >> 24 != 0) {
				break;
			}
			value = value << 7 | (b & 0x7F);
			if (b < 0x80) {
				return value;
			}
		}
		throw this.data.invalid(this.at - 1, "WOFF2 font has a malformed number");
	}

	/**
	 * Read a WOFF2 255UInt16 number. Values below 253 fit in the first byte.
	 * @return the decoded value
	 */
	int short255() {
		int b = u8();
		return switch (b) {
			case 253 -> u16();
			case 254 -> u8() + 506;
			case 255 -> u8() + 253;
			default -> b;
		};
	}

	/**
	 * Copy bytes and advance the input cursor.
	 * @param n number of bytes
	 * @param out the destination
	 */
	void copy(int n, Output out) {
		this.data.part(this.at, n).writeTo(out);
		this.at += n;
	}

}
