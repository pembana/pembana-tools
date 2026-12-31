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

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import jakarta.servlet.Filter;
import jakarta.servlet.MultipartConfigElement;
import jakarta.servlet.ServletException;
import org.apache.commons.fileupload2.core.ProgressListener;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import org.pembana.tools.multipart.CommonsMultipartFile;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Check parser ownership, upload progress and limit enforcement over HTTP.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class CommonsMultipartUploadTests {

	@Test
	void commonsReceivesTheBodyAfterAnEarlyParameterLookup() throws Exception {
		try (var app = SpringApplication.run(Application.class, "--server.address=127.0.0.1", "--server.port=0",
				"--spring.servlet.multipart.max-file-size=5B"); HttpClient client = HttpClient.newHttpClient()) {
			assertThat(app.getBeansOfType(MultipartConfigElement.class)).isEmpty();
			String port = app.getEnvironment().getRequiredProperty("local.server.port");
			URI endpoint = URI.create("http://127.0.0.1:" + port + "/upload");
			var accepted = upload(client, endpoint, "hello");
			assertThat(accepted.statusCode()).isEqualTo(200);
			assertThat(accepted.body()).isEqualTo("label/hello");
			assertThat(app.getBean(AtomicLong.class).get()).isPositive();
			assertThat(upload(client, endpoint, "longer").statusCode()).isEqualTo(413);
		}
	}

	private HttpResponse<String> upload(HttpClient client, URI endpoint, String content) throws Exception {
		String body = "--part\r\nContent-Disposition: form-data; name=\"title\"\r\n\r\nlabel\r\n"
				+ "--part\r\nContent-Disposition: form-data; name=\"file\"; filename=\"name.txt\"\r\n"
				+ "Content-Type: text/plain\r\n\r\n" + content + "\r\n--part--\r\n";
		var request = HttpRequest.newBuilder(endpoint)
			.timeout(Duration.ofSeconds(10))
			.header("Content-Type", "multipart/form-data; boundary=part")
			.POST(HttpRequest.BodyPublishers.ofString(body))
			.build();
		return client.send(request, HttpResponse.BodyHandlers.ofString());
	}

	@SpringBootConfiguration
	@EnableAutoConfiguration
	@Import(Uploads.class)
	static class Application {

		@Bean
		AtomicLong bytesRead() {
			return new AtomicLong();
		}

		@Bean
		ProgressListener progressListener(AtomicLong bytesRead) {
			return (read, total, items) -> bytesRead.set(read);
		}

		@Bean
		Filter earlyParameterLookup() {
			return (request, response, chain) -> {
				if (request.getParameter("title") != null) {
					throw new ServletException("The container already parsed the upload");
				}
				chain.doFilter(request, response);
			};
		}

	}

	@RestController
	static class Uploads {

		@PostMapping("/upload")
		String upload(@RequestParam("title") String title, @RequestParam("file") MultipartFile file) throws IOException {
			assertThat(file).isInstanceOf(CommonsMultipartFile.class);
			return title + "/" + new String(file.getBytes(), StandardCharsets.UTF_8);
		}

	}

}
