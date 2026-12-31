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

package example;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.fileupload2.core.DiskFileItem;
import org.apache.commons.fileupload2.core.FileItem;
import org.apache.commons.fileupload2.core.FileItemFactory;
import org.apache.commons.fileupload2.jakarta.servlet6.JakartaServletFileUpload;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.SpringVersion;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import org.pembana.tools.multipart.CommonsMultipartFile;
import org.pembana.tools.multipart.CommonsMultipartResolver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Send the same requests to plain MVC and Boot using only the packaged library.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
@Configuration(proxyBeanMethods = false)
class UploadScenario {

	private static final String BODY = field("a") + file("one") + field("b") + file("two") + "--boundary--\r\n";

	@Bean
	Probe multipartResolver() {
		Probe resolver = new Probe();
		resolver.setMaxInMemorySize(1);
		resolver.setSupportedMethods("POST", "PUT");
		resolver.setDefaultEncoding("UTF-8");
		resolver.setMaxUploadSize(25L * 1024 * 1024);
		resolver.setMaxUploadSizePerFile(10L * 1024 * 1024);
		resolver.setProgressListener((read, total, index) -> resolver.callbacks.incrementAndGet());
		return resolver;
	}

	static void exercise(ApplicationContext context, int port) throws Exception {
		assertEquals(System.getProperty("expected.spring"), SpringVersion.getVersion());
		assertTrue(CommonsMultipartResolver.class.getResource("CommonsMultipartResolver.class").toString()
			.startsWith("jar:"));
		Probe resolver = context.getBean("multipartResolver", Probe.class);
		assertEquals(25L * 1024 * 1024, resolver.getFileUpload().getMaxSize());
		assertEquals(resolver.getFileItemFactory(), resolver.getFileUpload().getFileItemFactory());
		try (HttpClient client = HttpClient.newHttpClient()) {
			for (boolean lazy : new boolean[] { false, true }) {
				resolver.setResolveLazily(lazy);
				send(client, port, "POST", "fields?tag=q", 200, "a,b,q/a,b,q/2", resolver);
				send(client, port, "PUT", "bind", 200, "one,two/a,b", resolver);
				send(client, port, "POST", "async", 200, "one", resolver);
				send(client, port, "POST", "failure", 422, "one", resolver);
				send(client, port, "PATCH", "raw", 200, BODY, resolver);
			}
		}
		assertTrue(resolver.parsers.get() > 0);
	}

	private static void send(HttpClient client, int port, String method, String endpoint, int status, String expected,
			Probe resolver) throws Exception {
		int before = resolver.parses.get();
		int callbacks = resolver.callbacks.get();
		var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/" + endpoint))
			.timeout(Duration.ofSeconds(10))
			.header("Content-Type", "multipart/form-data; boundary=boundary")
			.method(method, HttpRequest.BodyPublishers.ofString(BODY))
			.build();
		var response = client.send(request, HttpResponse.BodyHandlers.ofString());
		assertEquals(status, response.statusCode(), endpoint + " " + response.body());
		assertEquals(expected, response.body(), endpoint);
		boolean raw = method.equals("PATCH");
		int count = before + (raw ? 0 : 1);
		assertEquals(count, resolver.parses.get());
		assertEquals(!raw, resolver.callbacks.get() > callbacks);
		// A client can receive the response just before the dispatcher runs its finally block.
		if (!raw) {
			assertTrue(resolver.released.tryAcquire(5, TimeUnit.SECONDS), endpoint);
		}
		assertEquals(count, resolver.cleanups.get());
		assertEquals(count * 2, resolver.wrappers.get());
		assertEquals(count * 2, resolver.deleted.get());
	}

	private static String field(String value) {
		return "--boundary\r\nContent-Disposition: form-data; name=\"tag\"\r\n\r\n" + value + "\r\n";
	}

	private static String file(String value) {
		return "--boundary\r\nContent-Disposition: form-data; name=\"images\"; filename=\"photo\"\r\n"
				+ "Content-Type: text/plain\r\n\r\n" + value + "\r\n";
	}

	@RestController
	static class Uploads {

		@PostMapping("/fields")
		String fields(MultipartHttpServletRequest request) {
			String values = String.join(",", request.getParameterValues("tag"));
			String mapped = String.join(",", request.getParameterMap().get("tag"));
			return values + "/" + mapped + "/" + request.getFiles("images").size();
		}

		@PutMapping("/bind")
		String bind(@RequestParam("images") List<MultipartFile> images, @RequestParam("tag") List<String> tags)
				throws IOException {
			return text(images.getFirst()) + "," + text(images.getLast()) + "/" + String.join(",", tags);
		}

		@PostMapping("/async")
		Callable<String> async(@RequestPart("images") MultipartFile file) {
			return () -> text(file);
		}

		@PostMapping("/failure")
		Callable<String> failure(@RequestPart("images") MultipartFile file) {
			return () -> {
				throw new IllegalArgumentException(text(file));
			};
		}

		@ExceptionHandler(IllegalArgumentException.class)
		ResponseEntity<String> rejected(IllegalArgumentException ex) {
			return ResponseEntity.status(422).body(ex.getMessage());
		}

		@PatchMapping("/raw")
		String raw(HttpServletRequest request) throws IOException {
			return new String(request.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		}

		private static String text(MultipartFile file) throws IOException {
			return new String(file.getBytes(), StandardCharsets.UTF_8);
		}

	}

	static class Probe extends CommonsMultipartResolver {

		private final AtomicInteger parsers = new AtomicInteger();

		private final AtomicInteger parses = new AtomicInteger();

		private final AtomicInteger wrappers = new AtomicInteger();

		private final AtomicInteger callbacks = new AtomicInteger();

		private final AtomicInteger cleanups = new AtomicInteger();

		private final Semaphore released = new Semaphore(0);

		private final AtomicInteger deleted = new AtomicInteger();

		@Override
		protected JakartaServletFileUpload<?, ?> newFileUpload(FileItemFactory<?> factory) {
			this.parsers.incrementAndGet();
			return super.newFileUpload(factory);
		}

		@Override
		protected MultipartParsingResult parseRequest(HttpServletRequest request) {
			this.parses.incrementAndGet();
			return super.parseRequest(request);
		}

		@Override
		protected CommonsMultipartFile createMultipartFile(FileItem<?> item) {
			this.wrappers.incrementAndGet();
			return super.createMultipartFile(item);
		}

		@Override
		protected void cleanupFileItems(MultiValueMap<String, MultipartFile> files) {
			super.cleanupFileItems(files);
			for (MultipartFile file : files.get("images")) {
				var item = (DiskFileItem) ((CommonsMultipartFile) file).getFileItem();
				if (java.nio.file.Files.notExists(item.getPath())) {
					this.deleted.incrementAndGet();
				}
			}
			this.cleanups.incrementAndGet();
			this.released.release();
		}

	}

}
