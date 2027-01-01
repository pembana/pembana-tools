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

package org.pembana.tools.multipart;

import java.nio.charset.StandardCharsets;

import jakarta.servlet.ServletInputStream;
import org.jspecify.annotations.NullMarked;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Raw multipart request that counts input stream acquisitions.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
@NullMarked
final class UploadRequest extends MockHttpServletRequest {

	private boolean unknownLength;

	private int reads;

	UploadRequest(String parts) {
		super("POST", "/upload");
		setContentType("multipart/form-data; boundary=boundary");
		setContent((parts + "--boundary--").getBytes(StandardCharsets.UTF_8));
	}

	static String field(String value) {
		return part("tag", "", value);
	}

	static String file(String value) {
		return part("images", "; filename=\"file.txt\"\r\nContent-Type: text/plain", value);
	}

	static String part(String name, String headers, String value) {
		return "--boundary\r\nContent-Disposition: form-data; name=\"" + name + "\"" + headers + "\r\n\r\n" + value
				+ "\r\n";
	}

	UploadRequest unknownLength() {
		this.unknownLength = true;
		return this;
	}

	@Override
	public int getContentLength() {
		return this.unknownLength ? -1 : super.getContentLength();
	}

	@Override
	public ServletInputStream getInputStream() {
		this.reads++;
		return super.getInputStream();
	}

	int reads() {
		return this.reads;
	}

}
