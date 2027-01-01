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

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.servlet.ServletException;
import org.apache.commons.fileupload2.core.ProgressListener;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.annotation.RequestScope;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.context.support.StaticWebApplicationContext;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.multipart.support.MultipartFilter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Check filter ownership and isolation of Spring request-scoped progress.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class SpringIntegrationTests {

	@Test
	void filterParsesOnlySelectedMethodsAndReleasesFilesOnControllerFailure() throws Exception {
		var servlet = new MockServletContext();
		try (var context = new StaticWebApplicationContext()) {
			context.setServletContext(servlet);
			servlet.setAttribute(WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE, context);
			CommonsMultipartResolver resolver = new CommonsMultipartResolver();
			TestStorage storage = new TestStorage();
			resolver.setFileItemFactory(storage);
			AtomicInteger callbacks = new AtomicInteger();
			resolver.setProgressListener((read, total, items) -> callbacks.incrementAndGet());
			context.getBeanFactory().registerSingleton("multipartResolver", resolver);
			context.refresh();
			MultipartFilter filter = new MultipartFilter();
			filter.setServletContext(servlet);
			filter.setMultipartResolverBeanName("multipartResolver");
			UploadRequest request = new UploadRequest(UploadRequest.file("text"));
			request.setMethod("PATCH");
			filter.doFilter(request, new MockHttpServletResponse(), (raw, response) -> assertThat(raw).isSameAs(request));
			assertThat(request.reads()).isZero();
			assertThat(storage.items()).isEmpty();
			assertThat(callbacks).hasValue(0);
			resolver.setSupportedMethods("POST", "PUT", "PATCH");
			ServletException error = new ServletException("controller failed");
			assertThatExceptionOfType(ServletException.class)
				.isThrownBy(() -> filter.doFilter(request, new MockHttpServletResponse(), (raw, response) -> {
					assertThat(raw).isInstanceOf(MultipartHttpServletRequest.class);
					assertThat(storage.items().getFirst().deletions()).isZero();
					throw error;
				}))
				.isSameAs(error);
			assertThat(request.reads()).isOne();
			assertThat(storage.items().getFirst().deletions()).isOne();
			assertThat(callbacks.get()).isPositive();
			resolver.setMaxUploadSizePerFile(2);
			var oversized = new UploadRequest(UploadRequest.file("too large"));
			var oversizedResponse = new MockHttpServletResponse();
			assertThatExceptionOfType(MaxUploadSizeExceededException.class)
				.isThrownBy(() -> filter.doFilter(oversized, oversizedResponse, (raw, response) -> {
					throw new AssertionError("Oversized request reached the controller");
				}));
			assertThat(storage.items().getLast().deletions()).isOne();
		}
	}

	@Test
	void concurrentRequestsKeepTheirOwnProgressAndEncoding() throws Exception {
		try (var context = new AnnotationConfigWebApplicationContext();
				var executor = Executors.newVirtualThreadPerTaskExecutor()) {
			context.setServletContext(new MockServletContext());
			context.register(ProgressConfiguration.class);
			context.refresh();
			var resolver = context.getBean("multipartResolver", CommonsMultipartResolver.class);
			var progress = context.getBean(Progress.class);
			var utf = executor.submit(() -> upload(resolver, progress, StandardCharsets.UTF_8, "café"));
			var latin = executor.submit(() -> upload(resolver, progress, StandardCharsets.ISO_8859_1, "cafÃ©"));
			assertThat(utf.get(10, TimeUnit.SECONDS)).isNotEqualTo(latin.get(10, TimeUnit.SECONDS));
		}
	}

	private long upload(CommonsMultipartResolver resolver, Progress progress, Charset charset, String expected) {
		String padding = "a".repeat(charset.name().length() * 2000);
		var request = new UploadRequest(UploadRequest.field("café") + UploadRequest.file(padding));
		request.setCharacterEncoding(charset);
		var attributes = new ServletRequestAttributes(request);
		RequestContextHolder.setRequestAttributes(attributes);
		try {
			var parsed = resolver.resolveMultipart(request);
			try {
				assertThat(parsed.getParameter("tag")).isEqualTo(expected);
				assertThat(progress.readings()).isSorted().endsWith((long) request.getContentLength());
				return progress.total();
			}
			finally {
				resolver.cleanupMultipart(parsed);
			}
		}
		finally {
			attributes.requestCompleted();
			RequestContextHolder.resetRequestAttributes();
		}
	}

	@Configuration(proxyBeanMethods = false)
	static class ProgressConfiguration {

		private final CyclicBarrier overlap = new CyclicBarrier(2);

		@Bean
		@RequestScope
		Progress progress() {
			return new Progress(this.overlap);
		}

		@Bean
		CommonsMultipartResolver multipartResolver(Progress progress) {
			var resolver = new CommonsMultipartResolver();
			resolver.setProgressListener(progress);
			return resolver;
		}

	}

	static class Progress implements ProgressListener {

		private final CyclicBarrier barrier;

		private final List<Long> readings = new ArrayList<>();

		private long total;

		Progress(CyclicBarrier barrier) {
			this.barrier = barrier;
		}

		@Override
		public void update(long read, long length, int count) {
			if (this.readings.isEmpty()) {
				try {
					this.barrier.await(5, TimeUnit.SECONDS);
				}
				catch (Exception ex) {
					throw new IllegalStateException(ex);
				}
				this.total = length;
			}
			assertThat(length).isEqualTo(this.total);
			this.readings.add(read);
		}

		List<Long> readings() {
			return this.readings;
		}

		long total() {
			return this.total;
		}

	}

}
