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

	private static final int SIGNATURE = 0x774F4632;

	private static final int COLLECTION = 0x74746366;

	private static final String TAGS = "cmapheadhheahmtxmaxpnameOS/2postcvt fpgmglyflocaprepCFF" +
			" VORGEBDTEBLCgasphdmxkernLTSHPCLTVDMXvheavmtxBASEGDEFGPOSGSUBEBSCJSTFMATHCBDTCBLCCOLRCPALSVG" +
			" sbixacntavarbdatblocbslncvarfdscfeatfmtxfvargvar" +
			"hstyjustlcarmortmorxopbdproptrakZapfSilfGlatGlocFeatSill";


	private Woff2Utils() {
	}

	static boolean matches(byte[] file) {
		return file.length >= 4 && new Bytes(file).i32(0) == SIGNATURE;
	}

	static Tables decode(byte[] file) {
		Stream in = new Stream(file).skip(4);
		int flavor = in.i32();
		if (flavor == COLLECTION) {
			throw new IllegalArgumentException("WOFF2 collections are unsupported");
		}
		Tables tables = new Tables(flavor);
		in.skip(4);
		int n = in.u16();
		in.skip(6);
		int packed = in.size();
		in.skip(24);
		String[] tags = new String[n];
		int[] sizes = new int[n];
		Transforms transforms = new Transforms();
		int total = 0;
		for (int i = 0; i < n; i++) {
			int flags = in.u8();
			int known = flags & 0x3F;
			tags[i] = (known == 0x3F) ? in.tag() : TAGS.substring(4 * known, 4 * known + 4);
			sizes[i] = transforms.readLength(in, tags[i], flags >>> 6);
			total += sizes[i];
			if (total < 0) {
				throw new IllegalArgumentException("WOFF2 font is too large");
			}
		}
		Bytes data = new Bytes(BrotliDecoder.decompress(file, in.at(packed), packed, total));
		int at = 0;
		for (int i = 0; i < n; i++) {
			tables.add(tags[i], data.part(at, sizes[i]));
			at += sizes[i];
		}
		transforms.restore(tables);
		return tables;
	}


	/**
	 * Track the independent outline and metrics transforms while reading the directory.
	 *
	 * @author Gunnar Hillert
	 */
	private static final class Transforms {

		private boolean outlines;

		private int locaLength = -1;

		private boolean metrics;


		int readLength(Stream in, String tag, int version) {
			int original = in.base128();
			// Only glyf and loca use version 3 for the null transform.
			boolean outline = tag.equals("glyf") || tag.equals("loca");
			if (version == (outline ? 3 : 0)) {
				return original;
			}
			if (version == 0 && tag.equals("glyf")) {
				this.outlines = true;
			}
			else if (version == 0 && tag.equals("loca")) {
				if (!this.outlines || in.base128() != 0) {
					throw new IllegalArgumentException("Invalid transformed loca entry");
				}
				this.locaLength = original;
				return 0;
			}
			else if (version == 1 && tag.equals("hmtx")) {
				this.metrics = true;
			}
			else {
				throw new IllegalArgumentException("Unknown transform version " + version + " for " + tag);
			}
			return in.base128();
		}

		void restore(Tables tables) {
			GlyphTables glyphs = null;
			if (this.outlines) {
				glyphs = new GlyphTables(tables.need("glyf"), this.locaLength);
				tables.replace("glyf", glyphs.glyf());
				tables.replace("loca", glyphs.loca());
				byte[] head = tables.copy("head");
				if (head.length < 52) {
					throw new IllegalArgumentException("Truncated head");
				}
				// Reconstructed offsets are always long, even if the source used short offsets.
				head[50] = 0;
				head[51] = 1;
				tables.replace("head", head);
			}
			if (this.metrics) {
				tables.replace("hmtx", GlyphTables.hmtx(tables, glyphs));
			}
		}

	}

}
