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

/**
 * Sequential cursor over a bounded view of the decoded font.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Stream {

	private final Bytes data;

	private int at;


	Stream(byte[] data) {
		this(new Bytes(data));
	}

	Stream(Bytes data) {
		this.data = data;
	}

	int at(int n) {
		if (n < 0 || n > this.data.length() - this.at) {
			throw new IllegalArgumentException("Truncated WOFF2");
		}
		return this.at;
	}

	Stream skip(int n) {
		this.at = at(n) + n;
		return this;
	}

	Stream take(int n) {
		Stream result = new Stream(this.data.part(this.at, n));
		this.at += n;
		return result;
	}

	private int advance(int size) {
		int previous = this.at;
		this.at += size;
		return previous;
	}

	int u8() {
		return this.data.u8(this.at++);
	}

	int u16() {
		return this.data.u16(advance(2));
	}

	int i16() {
		return this.data.i16(advance(2));
	}

	int i32() {
		return this.data.i32(advance(4));
	}

	int size() {
		return this.data.u32(advance(4));
	}

	String tag() {
		return this.data.tag(advance(4));
	}

	/**
	 * Decode a WOFF2 UIntBase128 integer.
	 * @return the decoded value
	 */
	int base128() {
		int value = 0;
		for (int i = 0; i < 5; i++) {
			int b = u8();
			if (i == 0 && b == 0x80 || value >> 24 != 0) {
				break;
			}
			value = value << 7 | b & 0x7F;
			if (b < 0x80) {
				return value;
			}
		}
		throw new IllegalArgumentException("WOFF2 font has a malformed number");
	}

	/**
	 * Decode a WOFF2 255UInt16 integer.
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
