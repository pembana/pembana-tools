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

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;
import org.springframework.util.unit.DataSize;

/**
 * Settings specific to Commons FileUpload. Shared upload settings come from
 * {@link org.springframework.boot.servlet.autoconfigure.MultipartProperties}.
 *
 * @param enabled whether to use Commons instead of the servlet container
 * @param maxPartCount maximum number of files and form fields combined, or -1 for unlimited
 * @param maxPartHeaderSize maximum size of the headers of a single part
 * @param supportedMethods complete list of HTTP methods eligible for multipart parsing
 * @param preserveFilename whether to retain directory components in client filenames
 * @author Gunnar Hillert
 * @since 1.0
 */
@ConfigurationProperties(prefix = "pembana.fileupload", ignoreUnknownFields = false)
public record CommonsMultipartProperties(@DefaultValue("true") boolean enabled,
		@DefaultValue("100") long maxPartCount, @DefaultValue("512B") DataSize maxPartHeaderSize,
		@DefaultValue("POST") List<String> supportedMethods, @DefaultValue("false") boolean preserveFilename) {

	/**
	 * Validate the parser limits and capture an immutable method list.
	 */
	public CommonsMultipartProperties {
		Assert.isTrue(maxPartCount >= -1, "max-part-count must be at least -1");
		Assert.isTrue(maxPartHeaderSize.toBytes() > 0 && maxPartHeaderSize.toBytes() <= Integer.MAX_VALUE,
				"max-part-header-size must be between 1 and 2147483647 bytes");
		Assert.notEmpty(supportedMethods, "supported-methods must contain at least one method");
		supportedMethods.forEach((method) -> Assert.hasText(method, "supported-methods must not contain blank methods"));
		supportedMethods = List.copyOf(supportedMethods);
	}

}
