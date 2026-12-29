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

import java.util.Arrays;

/**
 * Big-endian WOFF2 and hint program writer.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Output extends java.io.ByteArrayOutputStream {

	private final int limit;


	Output() {
		this(32, Integer.MAX_VALUE);
	}

	Output(int size) {
		this(size, size);
	}

	Output(int initialSize, int limit) {
		super(Math.min(initialSize, limit));
		this.limit = limit;
	}

	@Override
	public void write(int value) {
		if (this.count == this.buf.length) {
			grow(1);
		}
		this.buf[this.count++] = (byte) value;
	}

	@Override
	public void write(byte[] source, int offset, int length) {
		if (length > this.buf.length - this.count) {
			grow(length);
		}
		super.write(source, offset, length);
	}

	// Cap the backing array too, even when doubling would exceed the available space.
	private void grow(int length) {
		if (length > this.limit - this.count) {
			throw new IllegalArgumentException("Restored table exceeds decoded font limit");
		}
		int capacity = (int) Math.min(this.limit, this.buf.length * 2L);
		this.buf = Arrays.copyOf(this.buf, Math.max(capacity, this.count + length));
	}

	void u16(int value) {
		write(value >> 8);
		write(value);
	}

	void i32(int value) {
		u16(value >> 16);
		u16(value);
	}

	void align() {
		while ((size() & 3) != 0) {
			write(0);
		}
	}

}
