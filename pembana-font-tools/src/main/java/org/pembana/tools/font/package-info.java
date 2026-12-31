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
 * Export static OpenType font data from trusted variable fonts.
 *
 * <p>Start with {@link org.pembana.tools.font.StaticFont#prepare(byte[]) StaticFont.prepare},
 * choose settings with {@link org.pembana.tools.font.StaticFont#style() style()} and
 * export a new byte array with {@link org.pembana.tools.font.StaticFont.StyleBuilder#build() build()}.
 *
 * <pre class="code">
 * StaticFont font = StaticFont.prepare(woff2);
 * byte[] bold = font.style().weight(FontWeight.BOLD).build();
 * </pre>
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
@NullMarked
package org.pembana.tools.font;

import org.jspecify.annotations.NullMarked;
