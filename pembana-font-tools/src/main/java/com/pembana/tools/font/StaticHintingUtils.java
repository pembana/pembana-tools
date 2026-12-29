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

package com.pembana.tools.font;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * Preserve the instructions that keep strokes legible on a pixel grid. These hints
 * can depend on the font's weight or width, so the exported font supplies the selected
 * values whenever an instruction asks for them.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
abstract class StaticHintingUtils {

	/** Largest number of values that one variable-length push instruction can supply. */
	private static final int MAX_PUSH_COUNT = 255;


	/** Group the helpers for preserving pixel alignment when exporting a static font. */
	private StaticHintingUtils() {
	}

	/**
	 * Resolve the TrueType hint program and control values for a fixed instance.
	 * @param source the source tables
	 * @param normalized requested normalized coordinates
	 * @param out destination tables
	 */
	static void freeze(Tables source, double[] normalized, Map<String, byte[]> out) {
		for (String tag : List.of("fpgm", "prep", "gasp", "cvt ")) {
			Bytes in = source.get(tag);
			if (in == null) {
				continue;
			}
			byte[] copy = new byte[in.length()];
			in.copyTo(copy, 0);
			out.put(tag, copy);
		}

		Bytes cvar = source.get("cvar");
		if (cvar != null) {
			byte[] cvt = out.get("cvt ");
			if (cvt == null || (cvt.length & 1) != 0) {
				throw new IllegalArgumentException("cvar needs a valid control value table");
			}
			ByteBuffer values = ByteBuffer.wrap(cvt);
			double[] deltas = Gvar.controlDeltas(cvar, normalized, cvt.length / 2);
			for (int i = 0; i < deltas.length; i++) {
				long value = values.getShort(i * 2) + Math.round(deltas[i]);
				if (value < Short.MIN_VALUE || value > Short.MAX_VALUE) {
					throw new IllegalArgumentException("Control value out of range");
				}
				values.putShort(i * 2, (short) value);
			}
		}
		if (normalized.length > 0 && usesGetVariation(source)) {
			defineGetVariation(out, normalized);
		}
	}

	/**
	 * Check both shared and individual glyph programs for instructions that ask for the current
	 * variation settings.
	 * @param source original font tables
	 * @return whether the static font needs to supply fixed values for {@code GETVARIATION}
	 */
	private static boolean usesGetVariation(Tables source) {
		if (callsGetVariation(source.get("fpgm")) || callsGetVariation(source.get("prep"))) {
			return true;
		}
		Bytes maxp = source.need("maxp");
		if (maxp.u16(26) == 0) {
			return false;
		}
		Bytes glyf = source.need("glyf");
		Bytes loca = source.need("loca");
		boolean wide = source.need("head").u16(50) != 0;
		for (int i = 0; i < maxp.u16(4); i++) {
			Bytes data = Glyf.data(glyf, loca, wide, i);
			if (callsGetVariation(glyphInstructions(data))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Find the pixel alignment program after the path endpoints or component list.
	 * @param data glyph record, or null for an empty glyph
	 * @return the instruction bytes, or null when no program is present
	 */
	private static @Nullable Bytes glyphInstructions(@Nullable Bytes data) {
		if (data == null) {
			return null;
		}
		int contours = data.i16(0);
		int at = 10;
		if (contours >= 0) {
			at += 2 * contours;
		}
		else {
			boolean program = false;
			int flags;
			do {
				flags = data.u16(at);
				program |= (flags & 0x100) != 0;
				at += Glyf.size(flags);
			}
			while ((flags & 0x20) != 0);
			if (!program) {
				return null;
			}
		}
		return data.part(at + 2, data.u16(at));
	}

	/**
	 * Check whether a program uses the GETVARIATION instruction.
	 * @param code the optional instruction stream
	 * @return whether the instruction is present
	 */
	private static boolean callsGetVariation(@Nullable Bytes code) {
		if (code == null) {
			return false;
		}
		int at = 0;
		while (at < code.length()) {
			int op = code.u8(at++);
			if (op == 0x91) {
				return true;
			}
			int length = pushLength(code, at, op);
			if (length > code.length() - at) {
				throw new IllegalArgumentException("Truncated TrueType PUSH");
			}
			at += length;
		}
		return false;
	}

	/**
	 * Count the bytes to skip after a push instruction so a literal {@code 0x91} is never
	 * mistaken for {@code GETVARIATION}.
	 * @param code program being scanned
	 * @param at position just after the instruction
	 * @param op instruction byte
	 * @return size of the count and data, or zero for other instructions
	 */
	private static int pushLength(Bytes code, int at, int op) {
		if (op == 0x40 || op == 0x41) {
			return 1 + code.u8(at) * ((op == 0x40) ? 1 : 2);
		}
		if (op >= 0xb0 && op <= 0xbf) {
			return ((op & 7) + 1) * ((op < 0xb8) ? 1 : 2);
		}
		return 0;
	}

	/**
	 * Define GETVARIATION at the end of the preparation program.
	 * @param out destination tables
	 * @param normalized fixed design coordinates in normalized form
	 */
	private static void defineGetVariation(Map<String, byte[]> out, double[] normalized) {
		Output program = new Output();
		if (out.containsKey("prep")) {
			program.writeBytes(out.get("prep"));
		}
		program.write(0xb0); // PUSHB
		program.write(0x91); // GETVARIATION
		program.write(0x89); // IDEF
		for (int at = 0; at < normalized.length; at += MAX_PUSH_COUNT) {
			int count = Math.min(MAX_PUSH_COUNT, normalized.length - at);
			program.write(0x41); // NPUSHW
			program.write(count);
			for (int i = 0; i < count; i++) {
				program.u16(VariationUtils.round(normalized[at + i] * 16384));
			}
		}
		program.write(0x2d); // ENDF
		ByteBuffer maxp = ByteBuffer.wrap(out.get("maxp"));
		int definitions = Short.toUnsignedInt(maxp.getShort(22)) + 1;
		int stack = Math.max(Short.toUnsignedInt(maxp.getShort(24)) + 1, normalized.length);
		if (program.size() > 65535 || definitions > 65535 || stack > 65535) {
			throw new IllegalArgumentException("GETVARIATION exceeds TrueType program limits");
		}
		maxp.putShort(22, (short) definitions);
		maxp.putShort(24, (short) stack);
		out.put("prep", program.toByteArray());
	}

}
