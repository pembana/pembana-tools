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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verify that callers can reuse decoded fonts across weights and threads.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class PreparedTests {

	/**
	 * Identify which expectation about independent conversions failed.
	 * @param condition whether the expectation holds
	 * @param message description shown on failure
	 */
	private static void check(boolean condition, String message) {
		assertThat(condition).as(message).isTrue();
	}

	/** The two leaves reference the same component with different transformations. */
	private static void checkSeedling(byte[] bytes, int weight) {
		var t = new Tables(bytes);
		check(t.need("COLR").u16(0) == 0 && t.need("CPAL").u16(2) == 2, "Missing color layers");
		Bytes shape = Glyf.data(t.need("glyf"), t.need("loca"), true, 4);
		if (shape == null) {
			throw new IllegalStateException("Missing seedling glyph");
		}
		check(shape.i16(0) < 0, "Missing composite");
		check(t.need("hmtx").u16(4 * 4) == 1000, "Transformed advance");
		int step = (weight - 400) / 150;
		check(shape.i16(2) == 199 - 26 * step && shape.i16(6) == 845 + 30 * step && shape.i16(4) == 45 &&
				shape.i16(8) == 690 + 30 * step, "Unexpected leaf bounds");
	}

	/**
	 * A pair of one-point shapes collide in the cache. The compound positions one by
	 * translation and attaches the second at the first point, without changing either
	 * source.
	 */
	@Test
	void cachedComponentsStayIndependent() {
		int count = 514;
		var header = ByteBuffer.allocate(36).putShort(34, (short) 1);
		var metrics = new Metrics(new Bytes(header.array()), new Bytes(new byte[2 * count + 2]), count);
		var loca = ByteBuffer.allocate((count + 1) * 4);
		for (int i = 1; i <= 512; i++) {
			loca.putInt(4 * i, 16);
		}
		loca.putInt(4 * 513, 32).putInt(4 * 514, 54);
		var data = ByteBuffer.allocate(54);
		for (int x : new int[] { 10, 50 }) {
			data.putShort((short) 1).putShort((short) x).putShort((short) 0);
			data.putShort((short) x).putShort((short) 0).putInt(0);
			data.put((byte) 0x33).put((byte) x);
		}
		data.putShort((short) -1).putLong(0);
		data.putShort((short) 0x22).putShort((short) 0).put((byte) 20).put((byte) 5);
		data.putShort((short) 0).putShort((short) 512).putShort((short) 0);
		var outlines = new Glyf(new Bytes(data.array()), new Bytes(loca.array()), true, metrics, null, null);
		check(outlines.instance(0).x[0] == 10 && outlines.instance(512).x[0] == 50, "Cache collision");
		var combined = outlines.instance(513);
		check(combined.size() == 2 && combined.x[0] == 30 && combined.x[1] == 30 && combined.y[0] == 5 &&
				combined.y[1] == 5, "Component point attachment");
		check(outlines.instance(512).x[0] == 50 && outlines.instance(0).x[0] == 10, "Cached points changed");
		data.put(52, (byte) 1);
		assertThatIllegalArgumentException().isThrownBy(() -> outlines.instance(513));
	}

	/**
	 * Compare repeated and concurrent exports with fresh conversions, even after changing the
	 * original input and earlier results.
	 * @param path variable test font to prepare
	 * @throws Exception if reading or converting the font fails or a task is interrupted
	 */
	private static void verify(Path path) throws Exception {
		byte[] source = Files.readAllBytes(path);
		boolean color = path.toString().endsWith(".woff2");
		int[] weights = { 400, 550, 700 };
		byte[][] reference = new byte[weights.length][];
		for (int i = 0; i < weights.length; i++) {
			var coordinates = Map.of("wght", weights[i]);
			reference[i] = StaticFont.instantiate(source, coordinates);
			if (color) {
				checkSeedling(reference[i], weights[i]);
			}
		}
		byte[] defaultReference = StaticFont.instantiate(source, Map.of());
		var prepared = StaticFont.prepare(source);
		Arrays.fill(source, (byte) 0);
		var settings = new java.util.HashMap<String, Integer>();
		settings.put("wght", 700);
		byte[] first = prepared.instantiate(settings);
		check(Arrays.equals(first, reference[2]), "Input mutation leaked");
		Arrays.fill(first, (byte) 0);
		settings.clear();
		check(Arrays.equals(defaultReference, prepared.instantiate(settings)), "Previous axis leaked");
		assertThatIllegalArgumentException().isThrownBy(() -> prepared.instantiate(Map.of("wght", Double.NaN)));
		var futures = new ArrayList<Future<byte[]>>();
		try (var pool = Executors.newFixedThreadPool(4)) {
			for (int i = 0; i < 48; i++) {
				int w = weights[i % weights.length];
				futures.add(pool.submit(() -> {
					byte[] face = prepared.instantiate(Map.of("wght", w));
					assertThat(prepared.style().weight(w).build()).isEqualTo(face);
					return face;
				}));
			}
			for (int i = 0; i < futures.size(); i++) {
				check(Arrays.equals(reference[i % weights.length], futures.get(i).get()), "Crossed font instances");
			}
		}
		check(Arrays.equals(defaultReference, prepared.instantiate(Map.of())), "Default changed");
	}

	/** Exercise three weights per font on four workers. */
	@Test
	void concurrentInstancesAreIndependent() throws Exception {
		Path dir = Path.of("src/test/resources/fixtures");
		verify(dir.resolve("vertical-demo-gvar.ttf"));
		verify(dir.resolve("vertical-demo-vvar.ttf"));
		verify(dir.resolve("seedling.woff2"));
	}

	/** Reject truncated headers and compressed payloads before reading out of bounds. */
	@Test
	void truncatedSourcesAreRejected() throws Exception {
		byte[] woff = Files.readAllBytes(Path.of("src/test/resources/fixtures/seedling.woff2"));
		for (int length : new int[] { 0, 3, 4, 24, woff.length / 2 }) {
			assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(Arrays.copyOf(woff, length)));
		}
	}

}
