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

import jakarta.servlet.MultipartConfigElement;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.annotation.Import;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Check the Commons-only configuration in an embedded Boot application.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class BootTests {

	@Test
	void servletUploads() throws Exception {
		try (var app = SpringApplication.run(Application.class, "--spring.servlet.multipart.enabled=false",
				"--server.address=127.0.0.1", "--server.port=0")) {
			assertTrue(app.getBeansOfType(MultipartConfigElement.class).isEmpty());
			UploadScenario.exercise(app, ((WebServerApplicationContext) app).getWebServer().getPort());
		}
	}

	@SpringBootConfiguration
	@EnableAutoConfiguration
	@Import(UploadScenario.class)
	static class Application {

	}

}
