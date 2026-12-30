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

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Check the public conversion API using the packaged two-layer seedling font.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class StaticFontTests {

	/** Bundled Seedling font used to check static exports. */
	private static final Path SEEDLING = Path.of("src/test/resources/fixtures/seedling.woff2");

	/** Discover available coordinates before requesting a face. */
	@Test
	void reportsAxesAndFileExtension() throws Exception {
		StaticFont font = StaticFont.prepare(Files.readAllBytes(SEEDLING));
		Map<String, Axis> axes = font.getAxes();
		assertThat(axes).containsOnlyKeys("wght").containsEntry("wght", new Axis("wght", 400, 400, 700));
		assertThatThrownBy(axes::clear).isInstanceOf(UnsupportedOperationException.class);
		assertThat(font.getOutputFormat()).isEqualTo(StaticFont.OutputFormat.TRUE_TYPE);
		assertThat(font.getOutputFormat().getFileExtension()).isEqualTo("ttf");
		assertThat(StaticFont.OutputFormat.OPEN_TYPE_CFF.getFileExtension()).isEqualTo("otf");
	}

	/** Validate names and coordinate limits on both entry points. */
	@Test
	void rejectsUnsupportedCoordinates() throws Exception {
		byte[] source = Files.readAllBytes(SEEDLING);
		StaticFont font = StaticFont.prepare(source);
		assertThatIllegalArgumentException().isThrownBy(() -> font.instantiate(Map.of("wdth", 100)))
			.withMessageContaining("wdth");
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.instantiate(source, Map.of("wght", 701)))
			.withMessageContaining("wght");
		assertThatIllegalArgumentException().isThrownBy(() -> new Axis("tag", 0, 0, 1));
		assertThatIllegalArgumentException().isThrownBy(() -> new Axis("wght", 1, 0, 2));
	}

	/** Test invalid calls from consumers that do not run static null analysis. */
	@Test
	@SuppressWarnings({ "NullAway", "DataFlowIssue" })
	void explainsNullArguments() throws Exception {
		StaticFont font = StaticFont.prepare(Files.readAllBytes(SEEDLING));
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare((byte[]) null))
			.withMessage("Source must not be null");
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare((InputStream) null))
			.withMessage("Source must not be null");
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare((Path) null))
			.withMessage("Source must not be null");
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(new byte[0], null))
			.withMessage("Limits must not be null");
		assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(SEEDLING, null))
			.withMessage("Limits must not be null");
		try (InputStream input = Files.newInputStream(SEEDLING)) {
			assertThatIllegalArgumentException().isThrownBy(() -> StaticFont.prepare(input, null))
				.withMessage("Limits must not be null");
			assertThat(input.read()).isEqualTo('w');
		}
		assertThatIllegalArgumentException().isThrownBy(() -> font.instantiate(null))
			.withMessage("Axes must not be null");
		assertThatIllegalArgumentException().isThrownBy(() -> font.instantiate(Map.of(), null))
			.withMessage("Advances must not be null");
		assertThatIllegalArgumentException().isThrownBy(() -> new Axis(null, 0, 0, 1))
			.withMessage("Tag must contain four characters");
		assertThatIllegalArgumentException().isThrownBy(() -> font.instantiate(Collections.singletonMap(null, 400)))
			.withMessage("Axis tag must not be null");
		assertThatIllegalArgumentException().isThrownBy(() -> font.instantiate(Collections.singletonMap("wght", null)))
			.withMessage("Axis value must not be null");
		StaticFont.StyleBuilder style = font.style();
		assertThatIllegalArgumentException().isThrownBy(() -> style.weight(null)).withMessage("Weight must not be null");
		assertThatIllegalArgumentException().isThrownBy(() -> style.axis(null, 400))
			.withMessage("Axis tag must not be null");
		assertThatIllegalArgumentException().isThrownBy(() -> style.advances(null))
			.withMessage("Advances must not be null");
	}

}
