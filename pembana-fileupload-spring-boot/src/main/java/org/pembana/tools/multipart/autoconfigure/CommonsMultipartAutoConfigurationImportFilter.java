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

import java.util.Arrays;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.AutoConfigurationImportFilter;
import org.springframework.boot.autoconfigure.AutoConfigurationMetadata;
import org.springframework.boot.servlet.autoconfigure.MultipartAutoConfiguration;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;

/**
 * Prevent Boot from enabling container parsing independently of the MVC resolver.
 * Leave Boot alone when the starter is disabled, excluded or absent from a slice.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class CommonsMultipartAutoConfigurationImportFilter implements AutoConfigurationImportFilter, EnvironmentAware {

	private boolean enabled;

	@Override
	public void setEnvironment(Environment environment) {
		this.enabled = Boolean.parseBoolean(environment.getProperty(CommonsMultipartAutoConfiguration.ENABLED, "true"))
				&& Boolean.parseBoolean(environment.getProperty(CommonsMultipartAutoConfiguration.MULTIPART_ENABLED, "true"));
	}

	@Override
	public boolean[] match(@Nullable String[] candidates, AutoConfigurationMetadata metadata) {
		boolean[] matches = new boolean[candidates.length];
		Arrays.fill(matches, true);
		// Boot's earlier classpath filters replace ineligible candidates with null.
		List<@Nullable String> names = Arrays.asList(candidates);
		if (this.enabled && names.contains(CommonsMultipartAutoConfiguration.class.getName())) {
			int index = names.indexOf(MultipartAutoConfiguration.class.getName());
			if (index >= 0) {
				matches[index] = false;
			}
		}
		return matches;
	}

}
