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

/**
 * Convert variable WOFF2, TrueType and OpenType fonts to static fonts.
 * Call {@link org.pembana.tools.font.StaticFont#style() style()} on a prepared
 * {@link org.pembana.tools.font.StaticFont} to start the fluent builder.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
module org.pembana.tools.font {

	requires static org.jspecify;

	exports org.pembana.tools.font;

}
