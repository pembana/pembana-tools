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

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import jakarta.servlet.MultipartConfigElement;
import org.apache.commons.fileupload2.core.DiskFileItemFactory;
import org.apache.commons.fileupload2.core.ProgressListener;
import org.apache.commons.fileupload2.jakarta.servlet6.JakartaServletFileUpload;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.servlet.autoconfigure.MultipartAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.multipart.MultipartResolver;
import org.springframework.web.multipart.support.AbstractMultipartHttpServletRequest;
import org.springframework.web.multipart.support.StandardServletMultipartResolver;
import org.springframework.web.servlet.DispatcherServlet;

import org.pembana.tools.multipart.CommonsMultipartResolver;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercise real auto-configuration discovery, including the import filter.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class CommonsMultipartAutoConfigurationTests {

	private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
		.withUserConfiguration(Application.class);

	@Test
	void starterAloneSelectsCommonsWithBootLimits() {
		this.runner.run((context) -> {
			assertThat(context).hasSingleBean(MultipartResolver.class)
				.doesNotHaveBean(MultipartAutoConfiguration.class)
				.doesNotHaveBean(MultipartConfigElement.class);
			var resolver = context.getBean("multipartResolver", CommonsMultipartResolver.class);
			assertThat(resolver.getFileUpload().getMaxFileSize()).isEqualTo(1024 * 1024);
			assertThat(resolver.getFileUpload().getMaxSize()).isEqualTo(10 * 1024 * 1024);
			assertThat(resolver.getFileUpload().getMaxFileCount()).isEqualTo(100);
			assertThat(resolver.getFileUpload().getMaxPartHeaderSize()).isEqualTo(512);
			assertThat(((DiskFileItemFactory) resolver.getFileItemFactory()).getThreshold()).isZero();
			assertThat(resolver.isMultipart(request("POST", "multipart/form-data"))).isTrue();
			assertThat(resolver.isMultipart(request("POST", "multipart/mixed"))).isTrue();
			assertThat(resolver.isMultipart(request("PUT", "multipart/form-data"))).isFalse();
		});
	}

	@Test
	void bindsBothPropertyGroupsAndDefersParsing(@TempDir Path directory) {
		Path storage = directory.resolve("uploads");
		this.runner.withPropertyValues("spring.servlet.multipart.max-file-size=1GB",
				"spring.servlet.multipart.max-request-size=1050MB", "spring.servlet.multipart.file-size-threshold=64KB",
				"spring.servlet.multipart.location=" + storage, "spring.servlet.multipart.resolve-lazily=true",
				"spring.servlet.multipart.strict-servlet-compliance=true", "pembana.fileupload.enabled=true",
				"pembana.fileupload.max-part-count=12", "pembana.fileupload.max-part-header-size=2KB",
				"pembana.fileupload.supported-methods=POST,PUT", "pembana.fileupload.preserve-filename=true")
			.run((context) -> {
				var resolver = context.getBean(CommonsMultipartResolver.class);
				assertThat(resolver.getFileUpload().getMaxFileSize()).isEqualTo(1024L * 1024 * 1024);
				assertThat(resolver.getFileUpload().getMaxSize()).isEqualTo(1050L * 1024 * 1024);
				assertThat(resolver.getFileUpload().getMaxFileCount()).isEqualTo(12);
				assertThat(resolver.getFileUpload().getMaxPartHeaderSize()).isEqualTo(2048);
				var factory = (DiskFileItemFactory) resolver.getFileItemFactory();
				assertThat(factory.getThreshold()).isEqualTo(65536);
				assertThat(factory.getRepository()).isEqualTo(storage).isDirectory();
				assertThat(resolver.isMultipart(new MockHttpServletRequest("POST", "/upload"))).isFalse();
				assertThat(resolver.isMultipart(request("POST", "multipart/mixed"))).isFalse();
				assertThat(resolver.isMultipart(request("PATCH", "multipart/form-data"))).isFalse();
				var request = request("PUT", "multipart/form-data");
				assertThat(resolver.isMultipart(request)).isTrue();
				String body = String.join("\r\n", "--part",
						"Content-Disposition: form-data; name=\"file\"; filename=\"dir/name.txt\"",
						"", "test", "--part--", "");
				request.setContent(body.getBytes(StandardCharsets.UTF_8));
				var parsed = (AbstractMultipartHttpServletRequest) resolver.resolveMultipart(request);
				try {
					assertThat(parsed.isResolved()).isFalse();
					assertThat(parsed.getFile("file")).isNotNull()
						.satisfies((file) -> assertThat(file.getOriginalFilename()).isEqualTo("dir/name.txt"));
				}
				finally {
					resolver.cleanupMultipart(parsed);
				}
			});
	}

	private MockHttpServletRequest request(String method, String contentType) {
		var request = new MockHttpServletRequest(method, "/upload");
		request.setContentType(contentType + "; boundary=part");
		return request;
	}

	@Test
	void optOutRestoresBothBootBeans() {
		assertServletParsing(this.runner.withPropertyValues("pembana.fileupload.enabled=false"));
	}

	@Test
	void excludingStarterRestoresBothBootBeans() {
		assertServletParsing(this.runner.withPropertyValues(
				"spring.autoconfigure.exclude=" + CommonsMultipartAutoConfiguration.class.getName()));
	}

	@Test
	void missingCommonsLeavesBootInCharge() {
		assertServletParsing(this.runner.withClassLoader(new FilteredClassLoader(JakartaServletFileUpload.class)));
	}

	@Test
	void servletApplicationWithoutMvcKeepsBootDefaults() {
		assertServletParsing(this.runner.withClassLoader(new FilteredClassLoader(DispatcherServlet.class)));
	}

	private void assertServletParsing(WebApplicationContextRunner contextRunner) {
		contextRunner.run((context) -> assertThat(context).hasSingleBean(StandardServletMultipartResolver.class)
			.hasSingleBean(MultipartConfigElement.class)
			.doesNotHaveBean(CommonsMultipartResolver.class));
	}

	@Test
	void disablingMultipartWinsEvenWhenStarterIsExplicitlyEnabled() {
		this.runner.withPropertyValues("spring.servlet.multipart.enabled=false", "pembana.fileupload.enabled=true")
			.run((context) -> assertThat(context).doesNotHaveBean(MultipartResolver.class)
				.doesNotHaveBean(MultipartConfigElement.class));
	}

	@Test
	void nonWebContextDoesNotConfigureMultipart() {
		new ApplicationContextRunner().withUserConfiguration(Application.class)
			.run((context) -> assertThat(context).doesNotHaveBean(MultipartResolver.class)
				.doesNotHaveBean(CommonsMultipartProperties.class));
	}

	@Test
	void applicationResolverKeepsItsOwnConfiguration() {
		var supplied = new CommonsMultipartResolver();
		this.runner.withBean("multipartResolver", MultipartResolver.class, () -> supplied)
			.withBean(CommonsMultipartResolverCustomizer.class, () -> (resolver) -> resolver.setMaxUploadSize(1))
			.run((context) -> {
				assertThat(context).hasSingleBean(MultipartResolver.class).doesNotHaveBean(MultipartConfigElement.class);
				assertThat(context.getBean("multipartResolver")).isSameAs(supplied);
				assertThat(supplied.getFileUpload().getMaxSize()).isEqualTo(-1);
			});
	}

	@Test
	void optOutRestoresServletConfigurationForAnApplicationResolver() {
		var supplied = new StandardServletMultipartResolver();
		this.runner.withBean("multipartResolver", MultipartResolver.class, () -> supplied)
			.withPropertyValues("pembana.fileupload.enabled=false")
			.run((context) -> {
				assertThat(context).hasSingleBean(MultipartResolver.class).hasSingleBean(MultipartConfigElement.class);
				assertThat(context.getBean("multipartResolver")).isSameAs(supplied);
			});
	}

	@Test
	void applicationServletConfigurationSurvives() {
		var element = new MultipartConfigElement("");
		this.runner.withBean(MultipartConfigElement.class, () -> element)
			.run((context) -> assertThat(context.getBean(MultipartConfigElement.class)).isSameAs(element));
	}

	@Test
	void customizersRunInOrderAfterStorageAndListenerSelection() {
		var factory = DiskFileItemFactory.builder().setThreshold(17).get();
		ProgressListener listener = (read, total, items) -> { };
		this.runner.withBean(DiskFileItemFactory.class, () -> factory)
			.withBean(ProgressListener.class, () -> listener)
			.withUserConfiguration(Customizers.class)
			.run((context) -> {
				var resolver = context.getBean(CommonsMultipartResolver.class);
				assertThat(resolver.getFileItemFactory()).isSameAs(factory);
				assertThat(resolver.getFileUpload().getProgressListener()).isSameAs(listener);
				assertThat(resolver.getFileUpload().getMaxFileCount()).isEqualTo(18);
			});
	}

	@ParameterizedTest
	@ValueSource(strings = { "location=uploads", "file-size-threshold=1KB" })
	void customStorageRejectsCompetingDiskSettings(String property) {
		this.runner.withBean(DiskFileItemFactory.class, () -> DiskFileItemFactory.builder().get())
			.withPropertyValues("spring.servlet.multipart." + property)
			.run((context) -> assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class)
				.hasStackTraceContaining("custom FileItemFactory"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "max-part-count=-2", "max-part-header-size=0B", "max-part-header-size=3GB",
			"supported-methods=" })
	void invalidParserSettingsFailAtStartup(String property) {
		this.runner.withPropertyValues("pembana.fileupload." + property)
			.run((context) -> assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalArgumentException.class)
				.hasStackTraceContaining(property.substring(0, property.indexOf('='))));
	}

	@Configuration(proxyBeanMethods = false)
	@EnableAutoConfiguration
	static class Application {

	}

	@Configuration(proxyBeanMethods = false)
	static class Customizers {

		@Bean
		@Order(2)
		CommonsMultipartResolverCustomizer incrementCount() {
			return (resolver) -> {
				var parser = resolver.getFileUpload();
				parser.setMaxFileCount(parser.getMaxFileCount() + 1);
			};
		}

		@Bean
		@Order(1)
		CommonsMultipartResolverCustomizer useFactoryThreshold() {
			return (resolver) -> {
				var factory = (DiskFileItemFactory) resolver.getFileItemFactory();
				assertThat(resolver.getFileUpload().getProgressListener()).isNotNull();
				resolver.getFileUpload().setMaxFileCount(factory.getThreshold());
			};
		}

	}

}
