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

import java.io.InputStream;
import java.util.zip.CRC32;

/**
 * Load and verify the RFC 7932 dictionary generated from Google Brotli 1.1.0.
 * Copyright (c) 2009, 2010, 2013-2016 by the Brotli Authors.
 * See the MIT license in {@code META-INF/notices/brotli.txt}.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class BrotliDictionaryUtils {

	/** Shared word list loaded from the packaged dictionary and checked before first use. */
	private static final byte[] DICTIONARY = load();


	/** Allow all decoders to use the same dictionary through a static accessor. */
	private BrotliDictionaryUtils() {
	}

	/**
	 * Read the bundled word list and verify its length and checksum so a damaged resource
	 * cannot silently change the decoded bytes.
	 * @return the verified dictionary bytes
	 */
	private static byte[] load() {
		try (InputStream in = BrotliDictionaryUtils.class.getResourceAsStream("brotli-dictionary.bin")) {
			if (in == null) {
				throw new IllegalStateException("Missing Brotli dictionary");
			}
			byte[] data = in.readAllBytes();
			CRC32 crc = new CRC32();
			crc.update(data);
			if (data.length != 122784 || crc.getValue() != 0x5136cb04L) {
				throw new IllegalStateException("Invalid Brotli dictionary");
			}
			return data;
		}
		catch (java.io.IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

	/**
	 * Supply the shared dictionary without allocating a new copy for each font.
	 * @return the original dictionary array, which callers must leave unchanged
	 */
	static byte[] builtIn() {
		return DICTIONARY;
	}

}
