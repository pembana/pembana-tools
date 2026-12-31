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

package org.pembana.tools.font;

import java.nio.ByteBuffer;
import java.util.Map;

/**
 * Keep the layout rules that apply at the chosen settings. These rules tell a text
 * renderer which glyphs to use and where to put them, for example how closely to
 * space the letters in {@code AV} or where to place an accent.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class StaticLayout {

	/** Editable table containing the positions or attachment points being resolved. */
	private final ByteBuffer pos;

	/** Adjustments for the chosen weight, width and other axis settings. */
	private final VariationStore store;

	/**
	 * Helper for keeping accents aligned when attachment positions fall between whole units.
	 */
	private final StaticMarks marks;


	/**
	 * Set up the adjustments for one layout table, keeping a copy of the original positions for
	 * mark placement.
	 * @param store changes at the selected axis values
	 * @param pos table to update
	 */
	private StaticLayout(VariationStore store, byte[] pos) {
		this.store = store;
		this.marks = new StaticMarks(pos, store);
		this.pos = ByteBuffer.wrap(pos);
	}

	/**
	 * Read an unsigned two-byte value without changing the buffer's position.
	 * @param buffer source table
	 * @param at byte position of the value
	 * @return a number from 0 to 65535
	 */
	private static int word(ByteBuffer buffer, int at) {
		return Short.toUnsignedInt(buffer.getShort(at));
	}

	/**
	 * Follow a two-byte offset measured from the start of a record.
	 * @param buffer source table
	 * @param base start of the record
	 * @param at position of the offset within that record
	 * @return absolute position of the referenced data
	 */
	private static int ref(ByteBuffer buffer, int base, int at) {
		return base + word(buffer, base + at);
	}

	/**
	 * Stop conversion when a layout feature cannot be preserved.
	 * @param supported whether the feature can be handled
	 * @param feature description to include in the error message
	 */
	private static void require(boolean supported, String feature) {
		if (!supported) {
			throw new IllegalArgumentException("Unsupported " + feature);
		}
	}

	/**
	 * Select the glyph substitutions and positioning rules for this face. Replace variable
	 * distances with fixed values for spacing, baselines and cursor positions.
	 * @param values normalized axis settings
	 * @param tables font tables to update in place
	 */
	static void freeze(double[] values, Map<String, byte[]> tables) {
		int[] coords = java.util.Arrays.stream(values).mapToInt((v) -> VariationUtils.round(v * 16384)).toArray();
		for (String tag : new String[] { "GSUB", "GPOS" }) {
			byte[] data = tables.get(tag);
			if (data != null) {
				try {
					tables.put(tag, selectFeatures(data, coords));
				}
				catch (RuntimeException ex) {
					throw FontFormatException.at(FontFormatException.Stage.INSTANTIATION, tag, ex);
				}
			}
		}
		if (tables.containsKey("BASE")) {
			freezeBaselines(tables.get("BASE"), values);
		}
		byte[] definitions = tables.get("GDEF");
		if (definitions == null) {
			return;
		}
		ByteBuffer defs = ByteBuffer.wrap(definitions);
		if (defs.getInt(0) != 0x00010003 || defs.getInt(14) == 0) {
			return;
		}
		VariationStore store = new VariationStore(new Bytes(definitions).asTable("GDEF").requiredRef32(14), values);
		byte[] pos = tables.get("GPOS");
		if (pos != null) {
			StaticLayout layout = new StaticLayout(store, pos);
			layout.rewriteLookups();
			tables.put("GPOS", layout.marks.finish(pos));
		}
		int carets = word(defs, 8);
		if (carets != 0) {
			new StaticLayout(store, definitions).freezeCarets(carets);
		}
		defs.putInt(14, 0).putShort(2, (short) 2);
	}

	/**
	 * Fix the cursor positions inside a combined glyph, such as an fi ligature. A format 3
	 * caret can reference a variable distance in {@code GDEF}.
	 * @param list start of the ligature caret list
	 */
	private void freezeCarets(int list) {
		for (int i = 0; i < word(this.pos, list + 2); i++) {
			int ligature = ref(this.pos, list, 4 + 2 * i);
			for (int j = 0; j < word(this.pos, ligature); j++) {
				coordinate(ref(this.pos, ligature, 2 + 2 * j));
			}
		}
	}

	/**
	 * Resolve the reference lines used to align different writing systems in horizontal and
	 * vertical text.
	 * @param table editable baseline table
	 * @param values normalized axis settings
	 */
	private static void freezeBaselines(byte[] table, double[] values) {
		ByteBuffer buffer = ByteBuffer.wrap(table);
		if (buffer.getInt(0) == 0x10000) {
			return;
		}
		require(buffer.getInt(0) == 0x10001, "BASE version");
		if (buffer.getInt(8) == 0) {
			return;
		}
		StaticLayout layout = new StaticLayout(new VariationStore(new Bytes(table).asTable("BASE").requiredRef32(8), values), table);
		for (int at : new int[] { 4, 6 }) {
			int axis = word(buffer, at);
			if (axis == 0) {
				continue;
			}
			int scripts = ref(buffer, axis, 2);
			for (int i = 0; i < word(buffer, scripts); i++) {
				layout.freezeScript(ref(buffer, scripts, 6 + 6 * i));
			}
		}
		buffer.putInt(8, 0).putShort(2, (short) 0);
	}

	/**
	 * Resolve the baselines and language-specific limits for one writing system.
	 * @param script start of the script record
	 */
	private void freezeScript(int script) {
		if (word(this.pos, script) != 0) {
			int data = ref(this.pos, script, 0);
			for (int i = 0; i < word(this.pos, data + 2); i++) {
				coordinate(data, 4 + 2 * i);
			}
		}
		if (word(this.pos, script + 2) != 0) {
			minMax(ref(this.pos, script, 2));
		}
		for (int i = 0; i < word(this.pos, script + 4); i++) {
			minMax(ref(this.pos, script, 10 + 6 * i));
		}
	}

	/**
	 * Follow an optional pointer to a baseline coordinate and leave missing entries alone.
	 * @param base record from which the pointer is measured
	 * @param field position of the pointer within the record
	 */
	private void coordinate(int base, int field) {
		int offset = word(this.pos, base + field);
		if (offset != 0) {
			coordinate(base + offset);
		}
	}

	/**
	 * Replace a variable baseline or cursor coordinate with its fixed position.
	 * @param at start of the coordinate record
	 */
	private void coordinate(int at) {
		if (word(this.pos, at) == 3) {
			apply(at, at + 2, at + 4);
			this.pos.putShort(at, (short) 1);
		}
	}

	/**
	 * Resolve the position limits for a script or language and any feature overrides.
	 * @param at start of the minimum and maximum record
	 */
	private void minMax(int at) {
		coordinate(at, 0);
		coordinate(at, 2);
		for (int i = 0; i < word(this.pos, at + 4); i++) {
			coordinate(at, 10 + 8 * i);
			coordinate(at, 12 + 8 * i);
		}
	}

	/**
	 * Choose the first set of alternative layout rules whose conditions match the selected
	 * face, then remove the link to the alternatives.
	 * @param table substitution or positioning table
	 * @param coords axis coordinates scaled by 16384
	 * @return the layout table with its selection fixed
	 */
	private static byte[] selectFeatures(byte[] table, int[] coords) {
		ByteBuffer buffer = ByteBuffer.wrap(table);
		if (buffer.getInt(0) == 0x10000) {
			return table;
		}
		require(buffer.getInt(0) == 0x10001, "layout table version");
		int variants = buffer.getInt(10);
		if (variants == 0) {
			return table;
		}
		require(buffer.getInt(variants) == 0x10000, "FeatureVariations version");
		int list = word(buffer, 6);
		for (int k = 0; k < buffer.getInt(variants + 4); k++) {
			int entry = variants + 8 + 8 * k;
			int condition = buffer.getInt(entry);
			if (condition == 0 || applies(buffer, variants + condition, coords)) {
				table = substituteFeatures(table, list, variants + buffer.getInt(entry + 4));
				break;
			}
		}
		ByteBuffer.wrap(table).putInt(10, 0).putShort(2, (short) 0);
		return table;
	}

	/**
	 * Point each affected feature at its chosen replacement. Copy a replacement to the end if
	 * the feature list cannot point backward to it.
	 * @param table current layout table
	 * @param list start of the feature list
	 * @param changes start of the replacement records
	 * @return the updated table, expanded if a feature had to move
	 */
	private static byte[] substituteFeatures(byte[] table, int list, int changes) {
		ByteBuffer buffer = ByteBuffer.wrap(table);
		for (int i = 0; i < word(buffer, changes + 4); i++) {
			int p = changes + 6 + 6 * i;
			int alternate = changes + buffer.getInt(p + 2);
			int offset = alternate - list;
			// Feature offsets are unsigned. When the alternate precedes the feature list,
			// move its lookup indices past the end of the existing table.
			if (offset <= 0) {
				require(word(buffer, alternate) == 0, "relocation of feature parameters");
				int size = 4 + 2 * word(buffer, alternate + 2);
				int end = table.length;
				byte[] result = java.util.Arrays.copyOf(table, end + size);
				System.arraycopy(table, alternate, result, end, size);
				table = result;
				buffer = ByteBuffer.wrap(table);
				offset = end - list;
			}
			require(offset > 0 && offset <= 65535, "feature table offset");
			buffer.putShort(list + 6 + 6 * word(buffer, p), (short) offset);
		}
		return table;
	}

	/**
	 * Check every required axis range, treating both endpoints as valid settings.
	 * @param buffer source layout table
	 * @param conditions start of the list of conditions
	 * @param coords axis coordinates scaled by 16384
	 * @return whether all conditions match
	 */
	private static boolean applies(ByteBuffer buffer, int conditions, int[] coords) {
		for (int i = 0; i < word(buffer, conditions); i++) {
			int c = conditions + buffer.getInt(conditions + 2 + 4 * i);
			require(word(buffer, c) == 1, "feature condition");
			int axis = coords[word(buffer, c + 2)];
			if (axis < buffer.getShort(c + 4) || axis > buffer.getShort(c + 6)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Read a reference to a variable distance and calculate its change for this face.
	 * @param index position of the variation index
	 * @return rounded change in font units
	 */
	private int adjustment(int index) {
		require(word(this.pos, index + 4) == 0x8000, "device table in variable layout");
		return VariationUtils.round(this.store.delta(word(this.pos, index), word(this.pos, index + 2)));
	}

	/**
	 * Apply the adjustment once, then clear the reference to it.
	 * @param base position from which the offset is measured
	 * @param value position of the original measurement
	 * @param device position of the optional adjustment offset
	 */
	private void apply(int base, int value, int device) {
		int offset = word(this.pos, device);
		if (offset == 0) {
			return;
		}
		int adjusted = this.pos.getShort(value) + adjustment(base + offset);
		require(adjusted == (short) adjusted, "position overflow");
		this.pos.putShort(value, (short) adjusted).putShort(device, (short) 0);
	}

	/**
	 * Resolve all the shifts and spacing changes in one positioning record.
	 * @param base origin for adjustment offsets
	 * @param start start of the record
	 * @param format bits indicating which measurements and offsets are present
	 * @return position immediately after this record
	 */
	private int valueRecord(int base, int start, int format) {
		require((format & ~255) == 0, "ValueFormat");
		int flags = format & 15;
		int devices = format >> 4;
		int cursor = start + 2 * Integer.bitCount(flags);
		for (int bit = 1; bit <= 8; bit *= 2) {
			if ((devices & bit) == 0) {
				continue;
			}
			require((flags & bit) != 0 || word(this.pos, cursor) == 0, "device-only adjustment");
			apply(base, start + 2 * Integer.bitCount(flags & (bit - 1)), cursor);
			cursor += 2;
		}
		return cursor;
	}

	/**
	 * Fix spacing between pairs of glyphs, whether the font lists individual pairs or groups
	 * glyphs into classes.
	 * @param s start of the pair positioning data
	 */
	private void pairs(int s) {
		int f1 = word(this.pos, s + 4);
		int f2 = word(this.pos, s + 6);
		if (word(this.pos, s) == 1) {
			for (int i = 0; i < word(this.pos, s + 8); i++) {
				int set = ref(this.pos, s, 10 + 2 * i);
				int p = set + 2;
				for (int j = 0; j < word(this.pos, set); j++) {
					p = valueRecord(set, valueRecord(set, p + 2, f1), f2);
				}
			}
		}
		else {
			require(word(this.pos, s) == 2, "pair positioning format");
			int p = s + 16;
			int count = Math.multiplyExact(word(this.pos, s + 12), word(this.pos, s + 14));
			for (int i = 0; i < count; i++) {
				p = valueRecord(s, valueRecord(s, p, f1), f2);
			}
		}
	}

	/**
	 * Resolve both coordinates of an attachment point, skipping an absent anchor.
	 * @param base origin for the anchor offset
	 * @param ref position containing the offset
	 */
	private void anchor(int base, int ref) {
		int offset = word(this.pos, ref);
		if (offset == 0) {
			return;
		}
		int a = base + offset;
		if (word(this.pos, a) == 3) {
			apply(a, a + 2, a + 6);
			apply(a, a + 4, a + 8);
			this.pos.putShort(a, (short) 1);
		}
	}

	/**
	 * Visit the attachment points for every row and every group of marks.
	 * @param a start of the anchor array
	 * @param classes number of mark classes per row
	 */
	private void anchorArray(int a, int classes) {
		int n = Math.multiplyExact(word(this.pos, a), classes);
		for (int i = 0; i < n; i++) {
			anchor(a, a + 2 + 2 * i);
		}
	}

	/**
	 * Follow any extension pointer and resolve the distances used by one positioning rule.
	 * @param type kind of positioning rule
	 * @param s start of the rule's data
	 */
	private void subtable(int type, int s) {
		if (type == 9) {
			require(word(this.pos, s) == 1, "extension positioning");
			type = word(this.pos, s + 2);
			s += this.pos.getInt(s + 4);
		}
		switch (type) {
			case 1 -> {
				boolean single = word(this.pos, s) == 1;
				int count = single ? 1 : word(this.pos, s + 6);
				int p = s + (single ? 6 : 8);
				for (int i = 0; i < count; i++) {
					p = valueRecord(s, p, word(this.pos, s + 4));
				}
			}
			case 2 -> pairs(s);
			case 3 -> {
				for (int i = 0; i < 2 * word(this.pos, s + 4); i++) {
					anchor(s, s + 6 + 2 * i);
				}
			}
			case 4, 5, 6 -> markAnchors(type, s);
			case 7, 8 -> {
				/* Context rules reference lookups already visited by the outer loop. */
			}
			default -> throw new IllegalArgumentException("Unsupported positioning lookup " + type);
		}
	}

	/**
	 * Resolve both ends of each attachment, even for letters sharing a glyph.
	 * @param type whether the mark attaches to a base, ligature or another mark
	 * @param s start of the attachment data
	 */
	private void markAnchors(int type, int s) {
		int classes = word(this.pos, s + 6);
		int markArray = ref(this.pos, s, 8);
		int base = ref(this.pos, s, 10);
		for (int i = 0; i < word(this.pos, markArray); i++) {
			anchor(markArray, markArray + 4 + 4 * i);
		}
		if (type == 5) {
			for (int i = 0; i < word(this.pos, base); i++) {
				anchorArray(ref(this.pos, base, 2 + 2 * i), classes);
			}
		}
		else {
			anchorArray(base, classes);
		}
	}

	/**
	 * Process positioning rules in order, setting aside marks that need special rounding and
	 * updating the other rules in place.
	 */
	private void rewriteLookups() {
		int list = word(this.pos, 8);
		for (int i = 0; i < word(this.pos, list); i++) {
			int lookup = ref(this.pos, list, 2 + 2 * i);
			if (this.marks.collect(list + 2 + 2 * i, lookup)) {
				continue;
			}
			for (int j = 0; j < word(this.pos, lookup + 4); j++) {
				subtable(word(this.pos, lookup), ref(this.pos, lookup, 6 + 2 * j));
			}
		}
	}

}
