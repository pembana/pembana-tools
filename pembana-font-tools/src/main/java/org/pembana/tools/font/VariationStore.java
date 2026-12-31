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

package org.pembana.tools.font;

import org.jspecify.annotations.Nullable;

/**
 * Read the changes to individual measurements from an OpenType ItemVariationStore.
 * For example, a wider face may need extra space after a letter. The outer index
 * selects a group of adjustments and the inner index selects one row in that group.
 * Each region of axis settings can contribute a different amount to the final change.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class VariationStore {

	/** Font data describing where each adjustment applies and how large it is. */
	private final Bytes store;

	/** Chosen position along each axis, measured relative to its default. */
	private final double[] at;

	/** Fraction of each region's adjustment to apply at the chosen position. */
	private final double[] shares;


	/**
	 * Compute the contribution of each region for this instance.
	 * @param store the item variation store
	 * @param at coordinates from {@link VariationUtils#normalized}
	 */
	VariationStore(Bytes store, double[] at) {
		this.store = store;
		this.at = at;
		Bytes regions = store.from(store.u32(2));
		this.shares = new double[regions.u16(2)];
		int axes = regions.u16(0);
		for (int r = 0; r < this.shares.length; r++) {
			double share = 1;
			for (int a = 0; a < axes && share != 0; a++) {
				int entry = 4 + 6 * (r * axes + a);
				share *= VariationUtils.share((a < at.length) ? at[a] : 0, regions.f2dot14(entry),
						regions.f2dot14(entry + 2), regions.f2dot14(entry + 4));
			}
			this.shares[r] = share;
		}
	}

	/**
	 * Find the group of adjustments named by the first half of a variation index.
	 * @param outer group number in the variation store
	 * @return the group's data, which must be present
	 */
	private Bytes data(int outer) {
		Bytes data = (outer < 0 || outer >= this.store.u16(6)) ? null : this.store.ref32(8 + 4 * outer);
		if (data == null) {
			throw new IllegalArgumentException("font has no variation data " + outer);
		}
		return data;
	}

	/**
	 * Count the regions referenced by an item variation data subtable.
	 * @param outer subtable index
	 * @return the number of regions
	 */
	int regions(int outer) {
		return data(outer).u16(4);
	}

	/**
	 * Look up one of the region weights for a subtable.
	 * @param outer subtable index
	 * @param i region position in the subtable
	 * @return the region contribution factor
	 */
	double share(int outer, int i) {
		int region = data(outer).u16(6 + 2 * i);
		return (region < this.shares.length) ? this.shares[region] : 0;
	}

	/**
	 * Combine changes from all regions that affect one value. Each region contributes in
	 * proportion to its influence at the chosen settings.
	 * @param outer group of adjustments
	 * @param inner row within the group
	 * @return the combined change before rounding, or zero if no data applies
	 */
	double delta(int outer, int inner) {
		if (this.at.length == 0 || outer >= this.store.u16(6)) {
			return 0;
		}
		Bytes data = this.store.ref32(8 + 4 * outer);
		if (data == null || inner >= data.u16(0)) {
			return 0;
		}
		int wordCount = data.u16(2);
		int words = wordCount & 0x7FFF;
		int n = data.u16(4);
		int small = ((wordCount & 0x8000) == 0) ? 1 : 2;
		int entry = 6 + 2 * n + inner * small * (n + words);
		double sum = 0;
		for (int i = 0; i < n; i++) {
			int size = (i < words) ? 2 * small : small;
			int value = switch (size) {
				case 1 -> data.i8(entry);
				case 2 -> data.i16(entry);
				default -> data.i32(entry);
			};
			entry += size;
			int region = data.u16(6 + 2 * i);
			if (region < this.shares.length) {
				sum += value * this.shares[region];
			}
		}
		return sum;
	}

	/**
	 * Resolve the adjustment for an optionally mapped index.
	 * @param map optional delta set index map
	 * @param i the index to resolve
	 * @return the interpolated delta
	 */
	double mapped(@Nullable Bytes map, int i) {
		int entry = (map != null) ? entry(map, i) : i;
		return delta(entry >>> 16, entry & 0xFFFF);
	}

	/**
	 * Decode an entry in a delta set index map.
	 * @param map the mapping table
	 * @param i the source index
	 * @return the outer index in the upper 16 bits and the inner index in the lower 16 bits
	 */
	static int entry(Bytes map, int i) {
		int format = map.u8(1);
		boolean wide = map.u8(0) == 1;
		int n = wide ? map.u32(2) : map.u16(2);
		if (n == 0) {
			return i;
		}
		int size = (format >> 4 & 3) + 1;
		int innerBits = (format & 15) + 1;
		int entry = map.unsigned((wide ? 6 : 4) + size * Math.min(i, n - 1), size);
		return entry >>> innerBits << 16 | (entry & ((1 << innerBits) - 1));
	}

}
