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
import java.util.Map;

/**
 * Freeze positioning adjustments and conditional features in OpenType layout tables.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class StaticLayout {

	private final ByteBuffer pos;

	private final VariationStore store;

	private final StaticMarks marks;


	private StaticLayout(VariationStore store, ByteBuffer pos) {
		this.store = store;
		this.marks = new StaticMarks(pos, store);
		this.pos = pos;
	}

	private static int word(ByteBuffer buffer, int at) {
		return Short.toUnsignedInt(buffer.getShort(at));
	}

	private static int ref(ByteBuffer buffer, int base, int at) {
		return base + word(buffer, base + at);
	}

	private static void require(boolean supported, String feature) {
		if (!supported) {
			throw new IllegalArgumentException("Unsupported " + feature);
		}
	}

	static void freeze(double[] values, Map<String, byte[]> tables) {
		int[] coords = java.util.Arrays.stream(values).mapToInt((v) -> VariationUtils.round(v * 16384)).toArray();
		tables.computeIfPresent("GSUB", (tag, data) -> selectFeatures(ByteBuffer.wrap(data), coords));
		tables.computeIfPresent("GPOS", (tag, data) -> selectFeatures(ByteBuffer.wrap(data), coords));
		ByteBuffer pos = tables.containsKey("GPOS") ? ByteBuffer.wrap(tables.get("GPOS")) : null;
		if (tables.containsKey("BASE")) {
			freezeBaselines(tables.get("BASE"), values);
		}
		if (!tables.containsKey("GDEF")) {
			return;
		}
		ByteBuffer defs = ByteBuffer.wrap(tables.get("GDEF"));
		if (defs.getInt(0) != 0x00010003 || defs.getInt(14) == 0) {
			return;
		}
		VariationStore store = new VariationStore(new Bytes(defs.array()).requiredRef32(14), values);
		if (pos != null) {
			StaticLayout layout = new StaticLayout(store, pos);
			layout.rewriteLookups();
			tables.put("GPOS", layout.marks.finish(pos));
		}
		int carets = word(defs, 8);
		if (carets != 0) {
			new StaticLayout(store, defs).freezeCarets(carets);
		}
		defs.putInt(14, 0).putShort(2, (short) 2);
	}

	// In GDEF, a format 3 caret coordinate may carry a VariationIndex.
	private void freezeCarets(int list) {
		for (int i = 0; i < word(this.pos, list + 2); i++) {
			int ligature = ref(this.pos, list, 4 + 2 * i);
			for (int j = 0; j < word(this.pos, ligature); j++) {
				coordinate(ref(this.pos, ligature, 2 + 2 * j));
			}
		}
	}

	private static void freezeBaselines(byte[] table, double[] values) {
		ByteBuffer buffer = ByteBuffer.wrap(table);
		if (buffer.getInt(0) == 0x10000) {
			return;
		}
		require(buffer.getInt(0) == 0x10001, "BASE version");
		if (buffer.getInt(8) == 0) {
			return;
		}
		StaticLayout layout = new StaticLayout(new VariationStore(new Bytes(table).requiredRef32(8), values), buffer);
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

	private void coordinate(int base, int field) {
		int offset = word(this.pos, base + field);
		if (offset != 0) {
			coordinate(base + offset);
		}
	}

	private void coordinate(int at) {
		if (word(this.pos, at) == 3) {
			apply(at, at + 2, at + 4);
			this.pos.putShort(at, (short) 1);
		}
	}

	private void minMax(int at) {
		coordinate(at, 0);
		coordinate(at, 2);
		for (int i = 0; i < word(this.pos, at + 4); i++) {
			coordinate(at, 10 + 8 * i);
			coordinate(at, 12 + 8 * i);
		}
	}

	private static byte[] selectFeatures(ByteBuffer buffer, int[] coords) {
		if (buffer.getInt(0) == 0x10000) {
			return buffer.array();
		}
		require(buffer.getInt(0) == 0x10001, "layout table version");
		int variants = buffer.getInt(10);
		if (variants == 0) {
			return buffer.array();
		}
		require(buffer.getInt(variants) == 0x10000, "FeatureVariations version");
		int list = word(buffer, 6);
		for (int k = 0; k < buffer.getInt(variants + 4); k++) {
			int entry = variants + 8 + 8 * k;
			int condition = buffer.getInt(entry);
			if (condition == 0 || applies(buffer, variants + condition, coords)) {
				buffer = substituteFeatures(buffer, list, variants + buffer.getInt(entry + 4));
				break;
			}
		}
		buffer.putInt(10, 0).putShort(2, (short) 0);
		return buffer.array();
	}

	private static ByteBuffer substituteFeatures(ByteBuffer buffer, int list, int changes) {
		for (int i = 0; i < word(buffer, changes + 4); i++) {
			int p = changes + 6 + 6 * i;
			int alternate = changes + buffer.getInt(p + 2);
			int offset = alternate - list;
			// Feature offsets are unsigned. When the alternate precedes the feature list,
			// move its lookup indices past the end of the existing table.
			if (offset <= 0) {
				require(word(buffer, alternate) == 0, "relocation of feature parameters");
				int size = 4 + 2 * word(buffer, alternate + 2);
				int end = buffer.capacity();
				byte[] result = java.util.Arrays.copyOf(buffer.array(), end + size);
				System.arraycopy(buffer.array(), alternate, result, end, size);
				buffer = ByteBuffer.wrap(result);
				offset = end - list;
			}
			require(offset > 0 && offset <= 65535, "feature table offset");
			buffer.putShort(list + 6 + 6 * word(buffer, p), (short) offset);
		}
		return buffer;
	}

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

	private int adjustment(int index) {
		require(word(this.pos, index + 4) == 0x8000, "device table in variable layout");
		return VariationUtils.round(this.store.delta(word(this.pos, index), word(this.pos, index + 2)));
	}

	private void apply(int base, int value, int device) {
		int offset = word(this.pos, device);
		if (offset == 0) {
			return;
		}
		int adjusted = this.pos.getShort(value) + adjustment(base + offset);
		require(adjusted == (short) adjusted, "position overflow");
		this.pos.putShort(value, (short) adjusted).putShort(device, (short) 0);
	}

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

	private void anchorArray(int a, int classes) {
		int n = Math.multiplyExact(word(this.pos, a), classes);
		for (int i = 0; i < n; i++) {
			anchor(a, a + 2 + 2 * i);
		}
	}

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
