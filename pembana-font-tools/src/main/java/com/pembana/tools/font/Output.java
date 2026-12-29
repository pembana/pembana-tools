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
 * Big-endian WOFF2 and hint program writer.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class Output extends java.io.ByteArrayOutputStream {


	Output() {
	}

	Output(int initialSize) {
		super(initialSize);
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
