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

import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verify that the command line converter writes a single new file per invocation.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class ConvertTests {

	/** Upright variable font used as input to the command-line converter. */
	private static final Path SOURCE = Path.of("src/test/resources/fixtures/figtree/Figtree-Variable.woff2");


	/**
	 * Honor the advance policy and protect an existing output file.
	 * @param directory isolated output directory
	 */
	@Test
	void writesRequestedStyleOnce(@TempDir Path directory) throws Exception {
		Path output = directory.resolve("bold.ttf");
		Convert.main(new String[] { SOURCE.toString(), output.toString(), "wght=700", "--hvar" });
		byte[] expected = StaticFont.instantiate(Files.readAllBytes(SOURCE), Map.of("wght", 700),
				StaticFont.Advances.HVAR);
		assertThatThrownBy(() -> Convert.main(new String[] { SOURCE.toString(), output.toString() }))
			.isInstanceOf(FileAlreadyExistsException.class);
		assertThat(Files.readAllBytes(output)).isEqualTo(expected);
	}

	/**
	 * Enforce both byte limits before creating the requested file.
	 * @param directory isolated output directory
	 */
	@Test
	void honorsByteLimits(@TempDir Path directory) throws Exception {
		Path output = directory.resolve("bounded.ttf");
		String inputLimit = "--max-input-bytes=" + Files.size(SOURCE);
		for (String argument : new String[] { "--max-input-bytes=" + (Files.size(SOURCE) - 1),
				"--max-decoded-bytes=1024", "--max-input-bytes=0", "--max-decoded-bytes=2147483648" }) {
			String[] args = { SOURCE.toString(), output.toString(), argument };
			assertThatIllegalArgumentException().isThrownBy(() -> Convert.main(args));
			assertThat(output).doesNotExist();
		}
		Convert.main(new String[] { SOURCE.toString(), output.toString(), inputLimit, "--max-decoded-bytes=64639" });
		assertThat(Files.readAllBytes(output)).isEqualTo(StaticFont.instantiate(Files.readAllBytes(SOURCE), Map.of()));
	}

	/**
	 * Reject duplicate or incomplete coordinates before creating the output.
	 * @param directory isolated output directory
	 */
	@Test
	void rejectsAmbiguousArguments(@TempDir Path directory) {
		Path output = directory.resolve("invalid.ttf");
		for (String argument : new String[] { "wght", "wght=700", "wdth=" }) {
			String[] args = { SOURCE.toString(), output.toString(), "wght=400", argument };
			assertThatIllegalArgumentException().isThrownBy(() -> Convert.main(args));
			assertThat(output).doesNotExist();
		}
	}

}
