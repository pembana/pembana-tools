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
import java.util.List;

import org.apache.commons.fileupload2.core.FileUploadByteCountLimitException;
import org.apache.commons.fileupload2.core.FileUploadSizeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Exercise the resolver with raw bodies and the real FileUpload parser.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class CommonsMultipartResolverParsingTests {

	private final CommonsMultipartResolver resolver = new CommonsMultipartResolver();

	@Test
	void requiresAnAllowedMethodAndMultipartContent() {
		UploadRequest request = new UploadRequest("");
		assertThat(this.resolver.isMultipart(request)).isTrue();
		for (String method : List.of("GET", "PUT", "PATCH", "DELETE")) {
			request.setMethod(method);
			assertThat(this.resolver.isMultipart(request)).isFalse();
		}
		this.resolver.setSupportedMethods("POST", "PUT");
		request.setMethod("PUT");
		assertThat(this.resolver.isMultipart(request)).isTrue();
		request.setMethod("PATCH");
		assertThat(this.resolver.isMultipart(request)).isFalse();
		this.resolver.setSupportedMethods("PATCH");
		assertThat(this.resolver.isMultipart(request)).isTrue();
		request.setContentType("text/plain");
		assertThat(this.resolver.isMultipart(request)).isFalse();
		request.setContentType(null);
		assertThat(this.resolver.isMultipart(request)).isFalse();
		assertThat(request.reads()).isZero();
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void bindsRepeatedFilesAndParametersOnce(boolean lazy) throws Exception {
		this.resolver.setResolveLazily(lazy);
		UploadRequest request = new UploadRequest(UploadRequest.field("first") + UploadRequest.file("photo")
				+ UploadRequest.field("") + UploadRequest.file(""));
		request.setQueryString("tag=q");
		request.addParameter("tag", "q");
		MultipartHttpServletRequest parsed = this.resolver.resolveMultipart(request);
		assertThat(request.reads()).isEqualTo(lazy ? 0 : 1);
		assertThat(parsed.getParameterValues("tag")).containsExactly("first", "", "q");
		assertThat(parsed.getParameterMap().get("tag")).containsExactly("first", "", "q");
		assertThat(parsed.getParameter("tag")).isEqualTo("first");
		var images = parsed.getFiles("images");
		assertThat(images).hasSize(2);
		assertThat(images.getFirst().getOriginalFilename()).isEqualTo("file.txt");
		assertThat(images.getFirst().getContentType()).isEqualTo("text/plain");
		assertThat(images.getFirst().getBytes()).asString(StandardCharsets.UTF_8).isEqualTo("photo");
		assertThat(images.getLast().isEmpty()).isTrue();
		assertThat(request.reads()).isOne();
		this.resolver.cleanupMultipart(parsed);
	}

	@Test
	void defersParsingUntilFirstAccess() {
		this.resolver.setResolveLazily(true);
		UploadRequest request = new UploadRequest(UploadRequest.file("a") + UploadRequest.field("b"));
		this.resolver.cleanupMultipart(this.resolver.resolveMultipart(request));
		assertThat(request.reads()).isZero();
		var parsed = this.resolver.resolveMultipart(request);
		assertThat(parsed.getFiles("images")).hasSize(1);
		assertThat(parsed.getParameter("tag")).isEqualTo("b");
		assertThat(request.reads()).isOne();
		this.resolver.cleanupMultipart(parsed);
	}

	@Test
	void decodesFieldsByPartThenRequestThenDefault() {
		this.resolver.setDefaultEncoding("UTF-8");
		UploadRequest request = new UploadRequest(UploadRequest.field("café")
				+ UploadRequest.part("special", "\r\nContent-Type: text/plain; charset=UTF-8", "花"));
		request.setCharacterEncoding(StandardCharsets.ISO_8859_1);
		var parsed = this.resolver.resolveMultipart(request);
		assertThat(parsed.getParameter("tag")).isEqualTo("cafÃ©");
		assertThat(parsed.getParameter("special")).isEqualTo("花");
		assertThat(parsed.getMultipartContentType("special")).isEqualTo("text/plain; charset=UTF-8");
		this.resolver.cleanupMultipart(parsed);
		var fallback = this.resolver.resolveMultipart(new UploadRequest(UploadRequest.field("café")));
		assertThat(fallback.getParameter("tag")).isEqualTo("café");
		this.resolver.cleanupMultipart(fallback);
	}

	@Test
	void decodesHeadersAndPreservesTheLastFieldContentType() {
		this.resolver.setPreserveFilename(true);
		var request = new UploadRequest(UploadRequest.part("images", "; filename=\"folder/花.txt\"", "x")
				+ UploadRequest.part("tag", "\r\nContent-Type: text/plain", "first") + UploadRequest.field("second"));
		request.setCharacterEncoding(StandardCharsets.UTF_8);
		var parsed = this.resolver.resolveMultipart(request);
		assertThat(parsed.getFiles("images").getFirst().getOriginalFilename()).isEqualTo("folder/花.txt");
		assertThat(parsed.getMultipartContentType("tag")).isNull();
		assertThat(parsed.getParameterValues("tag")).containsExactly("first", "second");
		this.resolver.cleanupMultipart(parsed);
	}

	@Test
	void usesTheSpringFallbackWithoutAnExplicitEncoding() {
		var request = new UploadRequest(UploadRequest.field("unused"));
		request.setContent((UploadRequest.field("café") + "--boundary--").getBytes(StandardCharsets.ISO_8859_1));
		var parsed = this.resolver.resolveMultipart(request);
		assertThat(parsed.getParameter("tag")).isEqualTo("café");
		this.resolver.cleanupMultipart(parsed);
	}

	@Test
	void enforcesFileLimitOnAlternateParser() {
		this.resolver.setMaxUploadSizePerFile(3);
		UploadRequest request = new UploadRequest(UploadRequest.file("four")).unknownLength();
		request.setCharacterEncoding(StandardCharsets.UTF_8);
		assertThatExceptionOfType(MaxUploadSizeExceededException.class)
			.isThrownBy(() -> resolveAndRead(request))
			.satisfies((ex) -> assertThat(ex.getMaxUploadSize()).isEqualTo(3))
			.withCauseInstanceOf(FileUploadByteCountLimitException.class);
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void enforcesWholeRequestLimitIncludingFraming(boolean unknown) {
		int length = new UploadRequest(UploadRequest.file("abc")).getContentLength();
		for (int limit : new int[] { 0, length - 1, length, length + 1, -1 }) {
			this.resolver.setMaxUploadSize(limit);
			UploadRequest request = new UploadRequest(UploadRequest.file("abc"));
			if (unknown) {
				request.unknownLength();
			}
			if (limit >= 0 && limit < length) {
				assertThatExceptionOfType(MaxUploadSizeExceededException.class)
					.isThrownBy(() -> resolveAndRead(request))
					.satisfies((ex) -> assertThat(ex.getMaxUploadSize()).isEqualTo(limit))
					.withCauseInstanceOf(FileUploadSizeException.class);
			}
			else {
				resolveAndRead(request);
			}
		}
	}

	@Test
	void rejectsMissingBoundary() {
		UploadRequest request = new UploadRequest("");
		request.setContentType("multipart/form-data");
		assertThatExceptionOfType(MultipartException.class).isThrownBy(() -> this.resolver.resolveMultipart(request));
	}

	private void resolveAndRead(UploadRequest request) {
		var parsed = this.resolver.resolveMultipart(request);
		try {
			parsed.getMultiFileMap();
		}
		finally {
			this.resolver.cleanupMultipart(parsed);
		}
	}

}
