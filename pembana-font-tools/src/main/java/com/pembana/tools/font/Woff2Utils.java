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

import com.pembana.tools.font.internal.brotli.BrotliDecoder;

/**
 * WOFF2 decompression only. Keep the decompressed tables for reuse by all instances.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
abstract class Woff2Utils {

	/** The four bytes spelling {@code wOF2} at the start of a WOFF2 file. */
	private static final int SIGNATURE = 0x774F4632;

	/** The {@code ttcf} marker identifies a collection of fonts, which this reader rejects. */
	private static final int COLLECTION = 0x74746366;

	/** Four-character table names in the order used by WOFF2's compact numeric identifiers. */
	private static final String TAGS = "cmapheadhheahmtxmaxpnameOS/2postcvt fpgmglyflocaprepCFF" +
			" VORGEBDTEBLCgasphdmxkernLTSHPCLTVDMXvheavmtxBASEGDEFGPOSGSUBEBSCJSTFMATHCBDTCBLCCOLRCPALSVG" +
			" sbixacntavarbdatblocbslncvarfdscfeatfmtxfvargvar" +
			"hstyjustlcarmortmorxopbdproptrakZapfSilfGlatGlocFeatSill";


	/** Keep WOFF2 detection and decoding available as static operations. */
	private Woff2Utils() {
	}

	/**
	 * Check the file header so the file name and extension do not affect format detection.
	 * @param file source font bytes
	 * @return whether the first four bytes spell {@code wOF2}
	 */
	static boolean matches(byte[] file) {
		return file.length >= 4 && new Bytes(file).i32(0) == SIGNATURE;
	}

	/**
	 * Read the table directory, decompress the shared Brotli stream and split it back into font
	 * tables. Some tables need further reconstruction before use.
	 * @param file a single WOFF2 font
	 * @param limits size limits for the decoded data
	 * @return the restored tables indexed by name
	 */
	static Tables decode(byte[] file, FontLimits limits) {
		Stream in = new Stream(file).skip(4);
		int flavor = in.i32();
		if (flavor == COLLECTION) {
			throw new FontDataException(null, 4, "WOFF2 collections are unsupported");
		}
		Tables tables = new Tables(flavor, 4);
		if (in.size() != file.length) {
			throw new FontDataException(null, 8, "Invalid WOFF2 file length");
		}
		int n = in.u16();
		in.skip(2);
		// totalSfntSize is advisory. Check the directory and the actual output independently.
		limits.checkDecoded(in.size());
		int packed = in.size();
		in.skip(24);
		long sfntSize = 12L + 16L * n;
		limits.checkDecoded(sfntSize);
		// Every entry needs at least flags and one length byte, before the compressed data.
		if (file.length - in.at(packed) - packed < 2 * n) {
			throw new FontDataException(null, in.at(0), "Truncated WOFF2 directory");
		}
		String[] tags = new String[n];
		int[] sizes = new int[n];
		Transforms transforms = new Transforms();
		long total = 0;
		for (int i = 0; i < n; i++) {
			int flags = in.u8();
			int known = flags & 0x3F;
			tags[i] = (known == 0x3F) ? in.tag() : TAGS.substring(4 * known, 4 * known + 4);
			int original = in.base128();
			sfntSize += (original + 3L) & ~3L;
			limits.checkDecoded(sfntSize);
			sizes[i] = transforms.readLength(in, tags[i], flags >>> 6, original);
			total += sizes[i];
		}
		if (total > limits.maxDecodedBytes()) {
			throw new FontLimits.Exceeded("Brotli stream exceeds font byte limits");
		}
		int compressedOffset = in.at(packed);
		Bytes data;
		try {
			data = new Bytes(BrotliDecoder.decompress(file, compressedOffset, packed, total, limits));
		}
		catch (IllegalArgumentException ex) {
			throw new FontFormatException(FontFormatException.Stage.WOFF2, null, compressedOffset, "Invalid Brotli stream",
					ex);
		}
		int at = 0;
		for (int i = 0; i < n; i++) {
			tables.add(tags[i], data.part(at, sizes[i]));
			at += sizes[i];
		}
		transforms.restore(tables, limits.maxDecodedBytes());
		return tables;
	}


	/**
	 * Track which shapes and spacing values need rebuilding as each table is read.
	 * Each font starts with an empty list of changes. The directory tells us which
	 * tables were transformed before compression and which can be used as they are.
	 *
	 * @author Gunnar Hillert
	 */
	private static final class Transforms {

		/** Bytes already accounted for by tables that need no further reconstruction. */
		private int unchanged;

		/** Whether WOFF2 stored the glyph shapes in a form that needs rebuilding. */
		private boolean outlines;

		/** Original size of the glyph offset table in bytes, or -1 until known. */
		private int locaLength = -1;

		/** Whether the horizontal spacing table needs values recovered from the glyphs. */
		private boolean metrics;


		/**
		 * Determine how many bytes a table occupies in the decompressed stream and remember how
		 * to restore it. A transformed offset table takes no space there.
		 * @param in directory reader positioned after the original length
		 * @param tag four-character table name
		 * @param version transformation code from the directory entry
		 * @param original table size before WOFF2 encoding, in bytes
		 * @return number of bytes to take from the Brotli output
		 */
		int readLength(Stream in, String tag, int version, int original) {
			// Only glyf and loca use version 3 for the null transform.
			boolean outline = tag.equals("glyf") || tag.equals("loca");
			if (version == (outline ? 3 : 0)) {
				this.unchanged += original;
				return original;
			}
			if (version == 0 && tag.equals("glyf")) {
				this.outlines = true;
			}
			else if (version == 0) {
				// Only transformed loca remains after handling unchanged tables and glyf.
				if (!this.outlines || in.base128() != 0) {
					throw new FontDataException("loca", -1, "Invalid transformed loca entry");
				}
				this.locaLength = original;
				return 0;
			}
			else if (version == 1 && tag.equals("hmtx")) {
				this.metrics = true;
			}
			else {
				throw new FontDataException(tag, -1, "Unknown transform version " + version);
			}
			return in.base128();
		}

		/**
		 * Rebuild glyph shapes and their offsets before recovering any spacing values that
		 * depend on those shapes.
		 * @param tables tables to update in place
		 * @param maxDecodedBytes total byte budget for the restored tables
		 */
		void restore(Tables tables, int maxDecodedBytes) {
			// The original length is not a bound on rewritten glyphs or long offsets.
			int remaining = maxDecodedBytes - this.unchanged;
			GlyphTables glyphs = null;
			if (this.outlines) {
				glyphs = new GlyphTables(tables.need("glyf"), this.locaLength, remaining);
				tables.replace("glyf", glyphs.glyf());
				tables.replace("loca", glyphs.loca());
				remaining -= tables.entry("glyf").length() + tables.entry("loca").length();
				byte[] head = tables.copy("head");
				if (head.length < 52) {
					throw new FontDataException("head", 50, "Truncated head");
				}
				// Reconstructed offsets are always long, even if the source used short offsets.
				head[50] = 0;
				head[51] = 1;
				tables.replace("head", head);
			}
			if (this.metrics) {
				tables.replace("hmtx", GlyphTables.hmtx(tables, glyphs, remaining));
			}
		}

	}

}
