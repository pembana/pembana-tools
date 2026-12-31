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

import java.io.Serial;

import org.jspecify.annotations.Nullable;

/**
 * Carry a reader's location to the public API, where the processing stage is known.
 * Store only the identifier and position, never a view of the underlying data.
 *
 * @author Gunnar Hillert
 */
final class FontDataException extends IllegalArgumentException {

	@Serial
	private static final long serialVersionUID = 1L;

	final @Nullable String tag;

	final int offset;


	FontDataException(@Nullable String tag, int offset, String message) {
		super(message);
		this.tag = tag;
		this.offset = offset;
	}

}
