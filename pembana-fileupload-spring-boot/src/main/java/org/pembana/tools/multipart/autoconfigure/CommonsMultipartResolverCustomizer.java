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

package org.pembana.tools.multipart.autoconfigure;

import org.pembana.tools.multipart.CommonsMultipartResolver;

/**
 * Customize the auto-configured resolver after properties, storage and progress
 * callbacks have been applied. Customizers run in Spring order at startup.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
@FunctionalInterface
public interface CommonsMultipartResolverCustomizer {

	/**
	 * Apply final settings before the resolver serves requests.
	 * @param resolver the shared resolver
	 */
	void customize(CommonsMultipartResolver resolver);

}
