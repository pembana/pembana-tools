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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.commons.fileupload2.core.FileUploadByteCountLimitException;
import org.apache.commons.fileupload2.core.FileUploadFileCountLimitException;
import org.apache.commons.fileupload2.core.FileUploadSizeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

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
	void defersProgressAndStorageUntilFirstAccess() {
		this.resolver.setResolveLazily(true);
		TestStorage storage = new TestStorage();
		this.resolver.setFileItemFactory(storage);
		AtomicInteger callbacks = new AtomicInteger();
		this.resolver.setProgressListener((bytes, total, items) -> callbacks.incrementAndGet());
		UploadRequest request = new UploadRequest(UploadRequest.file("a") + UploadRequest.field("b"));
		this.resolver.cleanupMultipart(this.resolver.resolveMultipart(request));
		assertThat(callbacks).hasValue(0);
		assertThat(storage.items()).isEmpty();
		assertThat(request.reads()).isZero();
		var parsed = this.resolver.resolveMultipart(request);
		assertThat(parsed.getFiles("images")).hasSize(1);
		assertThat(parsed.getParameter("tag")).isEqualTo("b");
		assertThat(request.reads()).isOne();
		assertThat(callbacks.get()).isPositive();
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

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void preservesFileLimitAndCallbacksOnAlternateParser(boolean lazy) {
		this.resolver.setResolveLazily(lazy);
		this.resolver.setMaxUploadSize(1024);
		this.resolver.setMaxUploadSizePerFile(3);
		List<Long> totals = new ArrayList<>();
		this.resolver.setProgressListener((bytes, length, part) -> totals.add(length));
		this.resolver.setMaxInMemorySize(100);
		for (String part : List.of(UploadRequest.file("four"), UploadRequest.field("four"))) {
			UploadRequest request = new UploadRequest(part).unknownLength();
			request.setCharacterEncoding(StandardCharsets.UTF_8);
			assertThatExceptionOfType(MaxUploadSizeExceededException.class)
				.isThrownBy(() -> resolveAndRead(request))
				.satisfies((ex) -> assertThat(ex.getMaxUploadSize()).isEqualTo(3))
				.withCauseInstanceOf(FileUploadByteCountLimitException.class);
		}
		assertThat(totals).isNotEmpty().containsOnly(-1L);
		resolveAndRead(new UploadRequest(UploadRequest.file("ab") + UploadRequest.file("abc")));
		this.resolver.setMaxUploadSizePerFile(0);
		resolveAndRead(new UploadRequest(UploadRequest.file("")));
		var nonEmpty = new UploadRequest(UploadRequest.file("a"));
		assertThatExceptionOfType(MaxUploadSizeExceededException.class)
			.isThrownBy(() -> resolveAndRead(nonEmpty));
		this.resolver.setMaxUploadSizePerFile(-1);
		resolveAndRead(new UploadRequest(UploadRequest.file("abcd")));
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
	void distinguishesItemCountsFromByteLimits() {
		this.resolver.getFileUpload().setMaxFileCount(1);
		this.resolver.getFileUpload().setMaxPartHeaderSize(128);
		this.resolver.setFileItemFactory(new TestStorage());
		var twoParts = new UploadRequest(UploadRequest.field("a") + UploadRequest.file("b"));
		assertThatExceptionOfType(MultipartException.class)
			.isThrownBy(() -> resolveAndRead(twoParts))
			.isExactlyInstanceOf(MultipartException.class)
			.withCauseInstanceOf(FileUploadFileCountLimitException.class);
		var oversized = new UploadRequest(UploadRequest.part("tag", "\r\nX-Metadata: " + "v".repeat(128), "a"));
		assertThatExceptionOfType(MaxUploadSizeExceededException.class).isThrownBy(() -> resolveAndRead(oversized))
			.satisfies((ex) -> assertThat(ex.getMaxUploadSize()).isEqualTo(128));
	}

	@Test
	void rejectsInvalidLimitsAndMissingBoundary() {
		assertThatIllegalArgumentException().isThrownBy(() -> this.resolver.setMaxInMemorySize(-2));
		assertThatIllegalArgumentException().isThrownBy(() -> this.resolver.setMaxUploadSize(-2));
		assertThatIllegalArgumentException().isThrownBy(() -> this.resolver.setMaxUploadSizePerFile(-2));
		UploadRequest request = new UploadRequest("");
		request.setContentType("multipart/form-data");
		assertThatExceptionOfType(MultipartException.class).isThrownBy(() -> this.resolver.resolveMultipart(request));
	}

	@Test
	void remembersLazyFailureWithoutReopeningTheStream() {
		this.resolver.setResolveLazily(true);
		this.resolver.setMaxUploadSizePerFile(1);
		UploadRequest request = new UploadRequest(UploadRequest.file("xx"));
		var parsed = this.resolver.resolveMultipart(request);
		var first = Objects.requireNonNull(catchThrowableOfType(MaxUploadSizeExceededException.class,
				() -> parsed.getFile("images")));
		assertThatExceptionOfType(MultipartException.class).isThrownBy(() -> parsed.getParameter("tag"))
			.isSameAs(first);
		this.resolver.cleanupMultipart(parsed);
		assertThat(request.reads()).isOne();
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
