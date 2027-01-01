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
/*
 * Copyright 2002-2022 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
// Adapted from Spring Framework 5.3.39 for FileUpload 2 and Jakarta Servlet.
package org.pembana.tools.multipart;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.commons.fileupload2.core.DiskFileItem;
import org.apache.commons.fileupload2.core.DiskFileItemFactory;
import org.apache.commons.fileupload2.core.FileItemFactory;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.MutablePropertyValues;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterConfig;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.ServletRequestDataBinder;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.StaticWebApplicationContext;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.multipart.support.AbstractMultipartHttpServletRequest;
import org.springframework.web.multipart.support.ByteArrayMultipartFileEditor;
import org.springframework.web.multipart.support.MultipartFilter;
import org.springframework.web.multipart.support.StringMultipartFileEditor;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spring's multipart resolver tests with real FileUpload 2 requests and storage.
 *
 * @author Juergen Hoeller
 * @author Arjen Poutsma
 * @author Gunnar Hillert
 * @since 1.0
 */
@NullMarked
class CommonsMultipartResolverTests {

	@TempDir
	Path directory;

	@Test
	void isMultipartWithDefaultSetting() {
		CommonsMultipartResolver resolver = new CommonsMultipartResolver();

		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/");
		assertThat(resolver.isMultipart(request)).isFalse();

		request.setContentType(MediaType.MULTIPART_FORM_DATA_VALUE);
		assertThat(resolver.isMultipart(request)).isTrue();

		request.setContentType(MediaType.MULTIPART_MIXED_VALUE);
		assertThat(resolver.isMultipart(request)).isTrue();

		request.setContentType(MediaType.MULTIPART_RELATED_VALUE);
		assertThat(resolver.isMultipart(request)).isTrue();

		request = new MockHttpServletRequest("PUT", "/");
		assertThat(resolver.isMultipart(request)).isFalse();

		request.setContentType(MediaType.MULTIPART_FORM_DATA_VALUE);
		assertThat(resolver.isMultipart(request)).isFalse();

		request.setContentType(MediaType.MULTIPART_MIXED_VALUE);
		assertThat(resolver.isMultipart(request)).isFalse();

		request.setContentType(MediaType.MULTIPART_RELATED_VALUE);
		assertThat(resolver.isMultipart(request)).isFalse();
	}

	@Test
	void isMultipartWithSupportedMethods() {
		CommonsMultipartResolver resolver = new CommonsMultipartResolver();
		resolver.setSupportedMethods("POST", "PUT");

		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/");
		assertThat(resolver.isMultipart(request)).isFalse();

		request.setContentType(MediaType.MULTIPART_FORM_DATA_VALUE);
		assertThat(resolver.isMultipart(request)).isTrue();

		request.setContentType(MediaType.MULTIPART_MIXED_VALUE);
		assertThat(resolver.isMultipart(request)).isTrue();

		request.setContentType(MediaType.MULTIPART_RELATED_VALUE);
		assertThat(resolver.isMultipart(request)).isTrue();

		request = new MockHttpServletRequest("PUT", "/");
		assertThat(resolver.isMultipart(request)).isFalse();

		request.setContentType(MediaType.MULTIPART_FORM_DATA_VALUE);
		assertThat(resolver.isMultipart(request)).isTrue();

		request.setContentType(MediaType.MULTIPART_MIXED_VALUE);
		assertThat(resolver.isMultipart(request)).isTrue();

		request.setContentType(MediaType.MULTIPART_RELATED_VALUE);
		assertThat(resolver.isMultipart(request)).isTrue();
	}

	@Test
	void withApplicationContext() throws Exception {
		doTestWithApplicationContext(false);
	}

	@Test
	void withApplicationContextAndLazyResolution() throws Exception {
		doTestWithApplicationContext(true);
	}

	private void doTestWithApplicationContext(boolean lazy) throws Exception {
		MockServletContext servletContext = servletContext();
		try (StaticWebApplicationContext wac = new StaticWebApplicationContext()) {
			wac.setServletContext(servletContext);
			wac.refresh();
			CommonsMultipartResolver resolver = new CommonsMultipartResolver();
			resolver.setMaxUploadSize(1000);
			resolver.setMaxInMemorySize(100);
			resolver.setDefaultEncoding("UTF-8");
			resolver.setResolveLazily(lazy);
			resolver.setServletContext(Objects.requireNonNull(wac.getServletContext()));
			assertThat(resolver.getFileUpload().getMaxSize()).isEqualTo(1000);
			assertThat(diskFactory(resolver).getThreshold()).isEqualTo(100);
			assertThat(resolver.getFileUpload().getHeaderCharset()).isEqualTo(StandardCharsets.UTF_8);
			assertThat(diskFactory(resolver).getRepository()).isEqualTo(this.directory);

			UploadRequest originalRequest = upload(false);
			originalRequest.addParameter("getField", "getValue");
			assertThat(resolver.isMultipart(originalRequest)).isTrue();
			var request = (AbstractMultipartHttpServletRequest) resolver.resolveMultipart(originalRequest);
			assertThat(request.isResolved()).isEqualTo(!lazy);
			assertThat(originalRequest.reads()).isEqualTo(lazy ? 0 : 1);

			doTestParameters(request);
			assertThat(request.isResolved()).isTrue();
			doTestFiles(request);
			assertThat(originalRequest.reads()).isOne();
			resolver.cleanupMultipart(request);

			// Bind a fresh, disk-backed upload so we can observe deletion of every item.
			resolver.setMaxInMemorySize(1);
			doTestBinding(resolver, resolver.resolveMultipart(upload(false)));
		}
	}

	private void doTestParameters(MultipartHttpServletRequest request) {
		assertThat(Collections.list(request.getParameterNames())).containsExactlyInAnyOrder("field3", "field4",
				"getField");
		assertThat(request.getParameter("field3")).isEqualTo("value3");
		assertThat(request.getParameterValues("field3")).containsExactly("value3");
		assertThat(request.getParameter("field4")).isEqualTo("value4");
		assertThat(request.getParameterValues("field4")).containsExactly("value4", "value5");
		assertThat(request.getParameter("getField")).isEqualTo("getValue");

		Map<String, String[]> parameters = request.getParameterMap();
		assertThat(parameters).containsOnlyKeys("field3", "field4", "getField");
		assertThat(parameters.get("field3")).containsExactly("value3");
		assertThat(parameters.get("field4")).containsExactly("value4", "value5");
		assertThat(parameters.get("getField")).containsExactly("getValue");
	}

	private void doTestFiles(MultipartHttpServletRequest request) throws IOException {
		assertThat(request.getFileNames()).toIterable().containsExactlyInAnyOrder("field1", "field2", "field2x");
		MultipartFile file1 = Objects.requireNonNull(request.getFile("field1"));
		MultipartFile file2 = Objects.requireNonNull(request.getFile("field2"));
		MultipartFile file2x = Objects.requireNonNull(request.getFile("field2x"));

		Map<String, MultipartFile> fileMap = request.getFileMap();
		assertThat(fileMap).containsOnlyKeys("field1", "field2", "field2x")
			.containsEntry("field1", file1)
			.containsEntry("field2", file2)
			.containsEntry("field2x", file2x);

		MultiValueMap<String, MultipartFile> multiFileMap = request.getMultiFileMap();
		assertThat(multiFileMap).containsOnlyKeys("field1", "field2", "field2x");
		assertThat(multiFileMap.get("field1")).hasSize(2).contains(file1);
		assertThat(multiFileMap.getFirst("field1")).isEqualTo(file1);
		assertThat(multiFileMap.getFirst("field2")).isEqualTo(file2);
		assertThat(multiFileMap.getFirst("field2x")).isEqualTo(file2x);

		assertThat(file1.getContentType()).isEqualTo("type1");
		assertThat(file2.getContentType()).isEqualTo("type2");
		assertThat(file2x.getContentType()).isEqualTo("type2");
		assertThat(file1.getOriginalFilename()).isEqualTo("field1.txt");
		assertThat(file2.getOriginalFilename()).isEqualTo("field2.txt");
		assertThat(file2x.getOriginalFilename()).isEqualTo("field2x.txt");
		assertThat(file1.getBytes()).asString(StandardCharsets.UTF_8).isEqualTo("text1");
		assertThat(file2.getBytes()).asString(StandardCharsets.UTF_8).isEqualTo("text2");
		assertThat(file1.isEmpty()).isFalse();
		assertThat(file1.getSize()).isEqualTo(5);
		assertThat(file2.isEmpty()).isFalse();
		assertThat(file2.getSize()).isEqualTo(5);
		try (var stream1 = file1.getInputStream(); var stream2 = file2.getInputStream()) {
			assertThat(stream1.readAllBytes()).isEqualTo(file1.getBytes());
			assertThat(stream2.readAllBytes()).isEqualTo(file2.getBytes());
		}
		Path transfer1 = this.directory.resolve("transfer1");
		file1.transferTo(transfer1.toFile());
		Path transfer2 = this.directory.resolve("transfer2");
		file2.transferTo(transfer2.toFile());
		assertThat(transfer1).hasContent("text1");
		assertThat(transfer2).hasContent("text2");
	}

	private void doTestBinding(CommonsMultipartResolver resolver, MultipartHttpServletRequest request) throws IOException {
		MultipartTestBean1 mtb1 = new MultipartTestBean1();
		assertThat(mtb1.getField1()).isNull();
		assertThat(mtb1.getField2()).isNull();
		ServletRequestDataBinder binder = new ServletRequestDataBinder(mtb1, "mybean");
		binder.registerCustomEditor(byte[].class, new ByteArrayMultipartFileEditor());
		binder.bind(request);
		List<MultipartFile> file1List = request.getFiles("field1");
		MultipartFile file1a = file1List.get(0);
		MultipartFile file1b = file1List.get(1);
		MultipartFile file2 = Objects.requireNonNull(request.getFile("field2"));
		assertThat(mtb1.getField1()).containsExactly(file1a, file1b);
		assertThat(mtb1.getField2()).isEqualTo(file2.getBytes());

		MultipartTestBean2 mtb2 = new MultipartTestBean2();
		assertThat(mtb2.getField1()).isNull();
		assertThat(mtb2.getField2()).isNull();
		binder = new ServletRequestDataBinder(mtb2, "mybean");
		binder.registerCustomEditor(String.class, "field1", new StringMultipartFileEditor());
		binder.registerCustomEditor(String.class, "field2", new StringMultipartFileEditor("UTF-16"));
		binder.bind(request);
		assertThat(mtb2.getField1()).containsExactly(new String(file1a.getBytes(), StandardCharsets.UTF_8),
				new String(file1b.getBytes(), StandardCharsets.UTF_8));
		assertThat(mtb2.getField2()).isEqualTo(new String(file2.getBytes(), StandardCharsets.UTF_16));

		List<Path> files = stagedFiles(request);
		resolver.cleanupMultipart(request);
		assertThat(files).hasSize(4).allSatisfy((path) -> assertThat(path).doesNotExist());

		request = resolver.resolveMultipart(upload(true));
		binder.setBindEmptyMultipartFiles(false);
		String firstBound = mtb2.getField2();
		binder.bind(request);
		assertThat(mtb2.getField2()).isNotEmpty().isEqualTo(firstBound);
		resolver.cleanupMultipart(request);

		request = resolver.resolveMultipart(upload(true));
		binder.setBindEmptyMultipartFiles(true);
		binder.bind(request);
		assertThat(mtb2.getField2()).isEmpty();
		resolver.cleanupMultipart(request);
	}

	@Test
	void withServletContextAndFilter() throws Exception {
		MockServletContext servletContext = servletContext();
		try (StaticWebApplicationContext wac = new StaticWebApplicationContext()) {
			wac.setServletContext(servletContext);
			wac.registerSingleton("filterMultipartResolver", CommonsMultipartResolver.class,
					new MutablePropertyValues().add("maxInMemorySize", 1));
			wac.refresh();
			servletContext.setAttribute(WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE, wac);
			CommonsMultipartResolver resolver = new CommonsMultipartResolver(servletContext);
			assertThat(diskFactory(resolver).getRepository()).isEqualTo(this.directory);

			MockFilterConfig filterConfig = new MockFilterConfig(servletContext, "filter");
			filterConfig.addInitParameter("class", "notWritable");
			filterConfig.addInitParameter("unknownParam", "someValue");
			MultipartFilter filter = new MultipartFilter();
			filter.init(filterConfig);

			List<Path> files = new ArrayList<>();
			UploadRequest originalRequest = upload(false);
			FilterChain filterChain = trackUploads(originalRequest, files);
			FilterChain filterChain2 = (raw, response) -> filter.doFilter(raw, response, filterChain);
			filter.doFilter(originalRequest, new MockHttpServletResponse(), filterChain2);
			assertThat(originalRequest.reads()).isOne();
			assertThat(files).hasSize(4).allSatisfy((path) -> assertThat(path).doesNotExist());
		}
	}

	@Test
	void withServletContextAndFilterWithCustomBeanName() throws Exception {
		MockServletContext servletContext = servletContext();
		try (StaticWebApplicationContext wac = new StaticWebApplicationContext()) {
			wac.setServletContext(servletContext);
			wac.refresh();
			wac.registerSingleton("myMultipartResolver", CommonsMultipartResolver.class,
					new MutablePropertyValues().add("maxInMemorySize", 1));
			servletContext.setAttribute(WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE, wac);
			CommonsMultipartResolver resolver = new CommonsMultipartResolver(servletContext);
			assertThat(diskFactory(resolver).getRepository()).isEqualTo(this.directory);

			MockFilterConfig filterConfig = new MockFilterConfig(servletContext, "filter");
			filterConfig.addInitParameter("multipartResolverBeanName", "myMultipartResolver");

			List<Path> files = new ArrayList<>();
			UploadRequest originalRequest = upload(false);
			FilterChain filterChain = trackUploads(originalRequest, files);

			MultipartFilter filter = new MultipartFilter() {

				private boolean invoked;

				@Override
				protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
						FilterChain filterChain) throws ServletException, IOException {
					super.doFilterInternal(request, response, filterChain);
					// Replay the body for Spring's second pass through the same filter.
					originalRequest.setContent(originalRequest.getContentAsByteArray());
					super.doFilterInternal(request, response, filterChain);
					if (this.invoked) {
						throw new ServletException("Should not have been invoked twice");
					}
					this.invoked = true;
				}

			};
			filter.init(filterConfig);
			filter.doFilter(originalRequest, new MockHttpServletResponse(), filterChain);
			assertThat(originalRequest.reads()).isEqualTo(2);
			assertThat(files).hasSize(8).allSatisfy((path) -> assertThat(path).doesNotExist());
		}
	}

	private MockServletContext servletContext() {
		MockServletContext context = new MockServletContext();
		context.setAttribute(ServletContext.TEMPDIR, this.directory.toFile());
		return context;
	}

	private static DiskFileItemFactory diskFactory(CommonsMultipartResolver resolver) {
		FileItemFactory<?> factory = resolver.getFileItemFactory();
		return (DiskFileItemFactory) factory;
	}

	private FilterChain trackUploads(UploadRequest originalRequest, List<Path> files) {
		return (raw, response) -> {
			AbstractMultipartHttpServletRequest request = (AbstractMultipartHttpServletRequest) raw;
			assertThat(request.getRequest()).isSameAs(originalRequest);
			List<Path> staged = stagedFiles(request);
			assertThat(staged).hasSize(4);
			files.addAll(staged);
		};
	}

	private List<Path> stagedFiles(MultipartHttpServletRequest request) {
		List<Path> files = new ArrayList<>();
		for (List<MultipartFile> values : request.getMultiFileMap().values()) {
			for (MultipartFile value : values) {
				DiskFileItem item = (DiskFileItem) ((CommonsMultipartFile) value).getFileItem();
				assertThat(item.getPath()).exists().hasParent(this.directory);
				files.add(item.getPath());
			}
		}
		return files;
	}

	private static UploadRequest upload(boolean empty) {
		String field1 = file("field1", "type1", "field1.txt", "text1", empty);
		return new UploadRequest(field1 + field1 + file("field2", "type2", "C:\\mypath/field2.txt", "text2", empty)
				+ file("field2x", "type2", "C:/mypath\\field2x.txt", "text2", empty)
				+ UploadRequest.part("field3", "", "value3")
				+ UploadRequest.part("field4", "\r\nContent-Type: text/html; charset=iso-8859-1", "value4")
				+ UploadRequest.part("field4", "", "value5"));
	}

	private static String file(String field, String type, String name, String value, boolean empty) {
		String headers = "; filename=\"" + (empty ? "" : name) + "\"\r\nContent-Type: " + type;
		return UploadRequest.part(field, headers, empty ? "" : value);
	}

	public static class MultipartTestBean1 {

		private MultipartFile @Nullable [] field1;

		private byte @Nullable [] field2;

		@SuppressWarnings("unused") // Invoked reflectively by ServletRequestDataBinder.
		public void setField1(MultipartFile @Nullable [] field1) {
			this.field1 = field1;
		}

		public MultipartFile @Nullable [] getField1() {
			return this.field1;
		}

		@SuppressWarnings("unused") // Invoked reflectively by ServletRequestDataBinder.
		public void setField2(byte @Nullable [] field2) {
			this.field2 = field2;
		}

		public byte @Nullable [] getField2() {
			return this.field2;
		}

	}

	public static class MultipartTestBean2 {

		private String @Nullable [] field1;

		private @Nullable String field2;

		@SuppressWarnings("unused") // Invoked reflectively by ServletRequestDataBinder.
		public void setField1(String @Nullable [] field1) {
			this.field1 = field1;
		}

		public String @Nullable [] getField1() {
			return this.field1;
		}

		@SuppressWarnings("unused") // Invoked reflectively by ServletRequestDataBinder.
		public void setField2(@Nullable String field2) {
			this.field2 = field2;
		}

		public @Nullable String getField2() {
			return this.field2;
		}

	}

}
