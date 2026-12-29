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

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * OpenType mark placement uses the difference between two anchors. Rounding the two
 * coordinates independently can shift the result by one unit. A class with several
 * fractional offsets is split so it can store the exact rounded attachment distance.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class StaticMarks {

	private final ByteBuffer original;

	private final VariationStore store;

	private final List<Lookup> lookups = new ArrayList<>();


	StaticMarks(ByteBuffer source, VariationStore store) {
		this.original = ByteBuffer.wrap(source.array().clone());
		this.store = store;
	}

	private int u(int at) {
		return Short.toUnsignedInt(this.original.getShort(at));
	}

	private int target(int base, int at) {
		return base + u(at);
	}

	private double value(int anchor, int coord) {
		int value = this.original.getShort(anchor + coord);
		if (u(anchor) != 3 || u(anchor + coord + 4) == 0) {
			return value;
		}
		int delta = target(anchor, anchor + coord + 4);
		if (u(delta + 4) != 0x8000) {
			throw new IllegalArgumentException("Expected an anchor VariationIndex");
		}
		return value + this.store.delta(u(delta), u(delta + 2));
	}

	private @Nullable Anchor read(int base, int at) {
		if (u(at) == 0) {
			return null;
		}
		int p = target(base, at);
		if (u(p) < 1 || u(p) > 3) {
			throw new IllegalArgumentException("Invalid mark anchor format");
		}
		return new Anchor(value(p, 2), value(p, 4), ((u(p) == 2) ? u(p + 6) : -1));
	}

	private static short offset(int n) {
		if (n <= 0 || n > 65535) {
			throw new IllegalArgumentException("Mark table exceeds 16-bit offset");
		}
		return (short) n;
	}

	// Offsets are local to the MarkArray, BaseArray, Mark2Array or LigatureAttach.
	private static byte[] array(int count, List<Mark> records, boolean marks) {
		int data = Math.addExact(2, Math.multiplyExact(records.size(), marks ? 4 : 2));
		if (data > 65535) {
			throw new IllegalArgumentException("Oversized mark array");
		}
		ByteBuffer buffer = ByteBuffer.allocate(data + 8 * records.size());
		buffer.putShort(StaticFont.unsigned(count));
		Map<Fixed, Integer> offsets = new HashMap<>();
		int pos = data;
		for (Mark row : records) {
			if (marks) {
				buffer.putShort(StaticFont.unsigned(row.column));
			}
			Fixed fixed = row.anchor;
			if (fixed == null) {
				buffer.putShort((short) 0);
				continue;
			}
			Integer existing = offsets.get(fixed);
			if (existing == null) {
				existing = pos;
				offsets.put(fixed, pos);
				buffer.putShort(pos, (short) ((fixed.point < 0) ? 1 : 2));
				buffer.putShort(pos + 2, StaticFont.signed(fixed.x));
				buffer.putShort(pos + 4, StaticFont.signed(fixed.y));
				pos += 6;
				if (fixed.point >= 0) {
					buffer.putShort(pos, (short) fixed.point);
					pos += 2;
				}
			}
			buffer.putShort(offset(existing));
		}
		return Arrays.copyOf(buffer.array(), pos);
	}

	private byte[] base(int at, int kinds, Map<Column, Integer> columns, List<Anchor> own) {
		int count = u(at);
		if ((long) count * columns.size() > 32766) {
			throw new IllegalArgumentException("Too many mark class entries");
		}
		ArrayList<Mark> data = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			for (Map.Entry<Column, Integer> entry : columns.entrySet()) {
				Anchor anchor = read(at, at + 2 + 2 * (i * kinds + entry.getKey().kind));
				int index = entry.getValue();
				data.add(new Mark(index, ((anchor != null) ? anchor.relativeTo(own.get(index)) : null)));
			}
		}
		return array(count, data, false);
	}

	private byte[] ligatures(int at, int kinds, Map<Column, Integer> columns, List<Anchor> own) {
		int n = u(at);
		ByteBuffer offsets = ByteBuffer.allocate(2 + 2 * n);
		offsets.putShort((short) n);
		ByteArrayOutputStream data = new ByteArrayOutputStream();
		for (int i = 0; i < n; i++) {
			offsets.putShort(offset(offsets.capacity() + data.size()));
			data.writeBytes(base(target(at, at + 2 + 2 * i), kinds, columns, own));
		}
		byte[] result = Arrays.copyOf(offsets.array(), offsets.capacity() + data.size());
		System.arraycopy(data.toByteArray(), 0, result, offsets.capacity(), data.size());
		return result;
	}

	/**
	 * Enumerate the glyphs in coverage index order.
	 * @param at position of the coverage table
	 * @return the glyph indices
	 */
	private int[] coverage(int at) {
		int n = u(at + 2);
		if (u(at) == 1) {
			int[] ids = new int[n];
			for (int i = 0; i < n; i++) {
				ids[i] = u(at + 4 + 2 * i);
			}
			return ids;
		}
		if (u(at) != 2) {
			throw new IllegalArgumentException("Unknown coverage");
		}
		ArrayList<Integer> ids = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			int p = at + 4 + 6 * i;
			if (u(p + 4) != ids.size()) {
				throw new IllegalArgumentException("Invalid coverage order");
			}
			for (int g = u(p); g <= u(p + 2); g++) {
				ids.add(g);
			}
		}
		return ids.stream().mapToInt(Integer::intValue).toArray();
	}

	private static byte[] coverageBytes(List<Integer> ids) {
		ByteBuffer bytes = ByteBuffer.allocate(4 + 2 * ids.size());
		bytes.putShort((short) 1).putShort(StaticFont.unsigned(ids.size()));
		for (Integer id : ids) {
			bytes.putShort(id.shortValue());
		}
		return bytes.array();
	}

	// Large matrices can exceed 16-bit offsets when splitting mark classes. Emit one or more
	// small mark subtables, with disjoint mark coverages, inside a single extension lookup.
	boolean collect(int reference, int lookup) {
		int lookupType = u(lookup);
		if (lookupType != 9 && (lookupType < 4 || lookupType > 6)) {
			return false;
		}
		int n = u(lookup + 4);
		int type = 0;
		ArrayList<Integer> subtables = new ArrayList<>();
		boolean fractional = false;
		for (int j = 0; j < n; j++) {
			int s = target(lookup, lookup + 6 + 2 * j);
			type = lookupType;
			if (type == 9) {
				type = u(s + 2);
				if (type < 4 || type > 6) {
					return false;
				}
				s += this.original.getInt(s + 4);
			}
			if (u(s) != 1) {
				throw new IllegalArgumentException("Invalid mark positioning format");
			}
			subtables.add(s);
			fractional |= hasFractionalMarks(target(s, s + 8));
		}
		if (!fractional) {
			return false;
		}
		ArrayList<byte[]> parts = new ArrayList<>();
		for (int s : subtables) {
			append(parts, type, s);
		}
		int flags = u(lookup + 2);
		int filter = ((flags & 0x10) == 0) ? -1 : u(lookup + 6 + 2 * n);
		this.lookups.add(new Lookup(reference, flags, filter, type, parts));
		return true;
	}

	// Validate every anchor even after finding a fractional coordinate.
	private boolean hasFractionalMarks(int marks) {
		boolean fractional = false;
		for (int i = 0; i < u(marks); i++) {
			Anchor mark = read(marks, marks + 4 + 4 * i);
			if (mark == null) {
				throw new IllegalArgumentException("Missing mark anchor");
			}
			Fixed fixed = mark.fixed();
			if (mark.x != fixed.x || mark.y != fixed.y) {
				fractional = true;
			}
		}
		return fractional;
	}

	private int columnLimit(int type, int base, int count) {
		int rows = u(base);
		if (count != rows) {
			throw new IllegalArgumentException("Base coverage mismatch");
		}
		if (type == 5) {
			rows = 1;
			for (int i = 0; i < count; i++) {
				rows = Math.max(rows, u(target(base, base + 2 + 2 * i)));
			}
		}
		return Math.max(1, 60000 / (10 * Math.max(rows, 1)));
	}

	private void append(List<byte[]> parts, int type, int s) {
		int classes = u(s + 6);
		int m = target(s, s + 8);
		int b = target(s, s + 10);
		int[] ids = coverage(target(s, s + 2));
		if (ids.length != u(m)) {
			throw new IllegalArgumentException("Mark coverage mismatch");
		}
		List<Integer> heads = Arrays.stream(coverage(target(s, s + 4))).boxed().toList();
		int limit = columnLimit(type, b, heads.size());
		int i = 0;
		while (i < ids.length) {
			LinkedHashMap<Column, Integer> columns = new LinkedHashMap<>();
			ArrayList<Anchor> own = new ArrayList<>();
			ArrayList<Mark> records = new ArrayList<>();
			ArrayList<Integer> glyphs = new ArrayList<>();
			while (i < ids.length && records.size() < 3000) {
				int kind = u(m + 2 + 4 * i);
				Anchor mark = read(m, m + 4 + 4 * i);
				if (kind >= classes || mark == null) {
					throw new IllegalArgumentException("Invalid mark");
				}
				Fixed fixed = mark.fixed();
				Column key = new Column(kind, mark.x - fixed.x, mark.y - fixed.y);
				if (columns.size() >= limit && !columns.containsKey(key)) {
					break;
				}
				int column = columns.computeIfAbsent(key, (k) -> {
					int index = own.size();
					own.add(mark);
					return index;
				});
				records.add(new Mark(column, fixed));
				glyphs.add(ids[i++]);
			}
			byte[] markCoverage = coverageBytes(glyphs);
			byte[] baseCoverage = coverageBytes(heads);
			byte[] markArray = array(records.size(), records, true);
			byte[] baseArray = (type == 5) ? ligatures(b, classes, columns, own) : base(b, classes, columns, own);
			int mCov = 12;
			int bCov = mCov + markCoverage.length;
			int ma = bCov + baseCoverage.length;
			int ba = ma + markArray.length;

			ByteBuffer sub = ByteBuffer.allocate(ba + baseArray.length);
			sub.putShort((short) 1)
				.putShort(offset(mCov))
				.putShort(offset(bCov))
				.putShort(offset(columns.size()))
				.putShort(offset(ma))
				.putShort(offset(ba));
			sub.put(markCoverage).put(baseCoverage).put(markArray).put(baseArray);
			parts.add(sub.array());
		}
	}

	byte[] finish(ByteBuffer out) {
		if (this.lookups.isEmpty()) {
			return out.array();
		}
		int list = u(8);
		int data = out.capacity();
		int length = 0;
		for (Lookup valueLookup : this.lookups) {
			data += 6 + valueLookup.parts.size() * 10 + ((valueLookup.filtering < 0) ? 0 : 2);
			for (byte[] part : valueLookup.parts) {
				length = Math.addExact(length, part.length);
			}
		}
		ByteBuffer buffer = ByteBuffer.allocate(Math.addExact(data, length));
		buffer.put(out.array());
		for (Lookup valueLookup : this.lookups) {
			int lookup = buffer.position();
			buffer.putShort(valueLookup.reference, offset(lookup - list));
			buffer.putShort((short) 9).putShort((short) valueLookup.flags).putShort(offset(valueLookup.parts.size()));
			int headSize = 6 + 2 * valueLookup.parts.size() + ((valueLookup.filtering < 0) ? 0 : 2);
			for (int i = 0; i < valueLookup.parts.size(); i++) {
				buffer.putShort(offset(headSize + 8 * i));
			}
			if (valueLookup.filtering >= 0) {
				buffer.putShort((short) valueLookup.filtering);
			}
			for (byte[] part : valueLookup.parts) {
				int base = buffer.position();
				buffer.putShort((short) 1).putShort((short) valueLookup.type).putInt(data - base);
				buffer.put(data, part);
				data += part.length;
			}
		}
		return buffer.array();
	}


	/**
	 * Collect the subtables of a positioning lookup.
	 */
	private record Lookup(int reference, int flags, int filtering, int type, List<byte[]> parts) {
	}


	/**
	 * Store a variable attachment position before rounding.
	 */
	private record Anchor(double x, double y, int point) {
		Fixed fixed() {
			return new Fixed(VariationUtils.round(this.x), VariationUtils.round(this.y), this.point);
		}

		Fixed relativeTo(Anchor mark) {
			return new Fixed(VariationUtils.round(this.x - mark.x) + VariationUtils.round(mark.x),
					VariationUtils.round(this.y - mark.y) + VariationUtils.round(mark.y), this.point);
		}
	}


	/**
	 * Identify the attachment class and residual adjustments.
	 */
	private record Column(int kind, double dx, double dy) {
	}


	/**
	 * Store an integer attachment position.
	 */
	private record Fixed(int x, int y, int point) {
	}


	/**
	 * Pair a mark class with a resolved anchor.
	 */
	private record Mark(int column, @Nullable Fixed anchor) {
	}

}
