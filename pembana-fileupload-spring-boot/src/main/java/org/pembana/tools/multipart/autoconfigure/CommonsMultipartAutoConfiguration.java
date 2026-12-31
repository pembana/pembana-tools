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

import jakarta.servlet.Servlet;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.fileupload2.core.FileItemFactory;
import org.apache.commons.fileupload2.core.ProgressListener;
import org.apache.commons.fileupload2.jakarta.servlet6.JakartaServletFileUpload;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartResolver;

import org.pembana.tools.multipart.CommonsMultipartResolver;

/**
 * Configure Commons FileUpload as the multipart parser in Spring MVC applications.
 * The companion import filter leaves servlet multipart parsing disabled.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = Type.SERVLET)
@ConditionalOnClass(value = { Servlet.class, CommonsMultipartResolver.class, JakartaServletFileUpload.class,
		MultipartProperties.class }, name = "org.springframework.web.servlet.DispatcherServlet")
@ConditionalOnBooleanProperty(name = { CommonsMultipartAutoConfiguration.ENABLED,
		CommonsMultipartAutoConfiguration.MULTIPART_ENABLED }, matchIfMissing = true)
@EnableConfigurationProperties({ MultipartProperties.class, CommonsMultipartProperties.class })
@SuppressWarnings("BadImport") // Spring style requires the nested Type import in the annotation.
public final class CommonsMultipartAutoConfiguration {

	static final String ENABLED = "pembana.fileupload.enabled";

	static final String MULTIPART_ENABLED = "spring.servlet.multipart.enabled";

	CommonsMultipartAutoConfiguration() {
	}

	@Bean
	@ConditionalOnMissingBean(MultipartResolver.class)
	CommonsMultipartResolver multipartResolver(MultipartProperties multipart, CommonsMultipartProperties commons,
			ObjectProvider<FileItemFactory<?>> factories, ObjectProvider<ProgressListener> listeners,
			ObjectProvider<CommonsMultipartResolverCustomizer> customizers) throws IOException {
		CommonsMultipartResolver resolver;
		if (multipart.isStrictServletCompliance()) {
			resolver = new FormDataMultipartResolver();
		}
		else {
			resolver = new CommonsMultipartResolver();
		}
		configureStorage(resolver, multipart, factories);
		resolver.setMaxUploadSize(multipart.getMaxRequestSize().toBytes());
		resolver.setMaxUploadSizePerFile(multipart.getMaxFileSize().toBytes());
		resolver.setResolveLazily(multipart.isResolveLazily());
		resolver.setSupportedMethods(commons.supportedMethods().toArray(String[]::new));
		resolver.setPreserveFilename(commons.preserveFilename());
		resolver.getFileUpload().setMaxFileCount(commons.maxPartCount());
		resolver.getFileUpload().setMaxPartHeaderSize(Math.toIntExact(commons.maxPartHeaderSize().toBytes()));
		listeners.ifAvailable(resolver::setProgressListener);
		customizers.orderedStream().forEach((customizer) -> customizer.customize(resolver));
		return resolver;
	}

	private void configureStorage(CommonsMultipartResolver resolver, MultipartProperties multipart,
			ObjectProvider<FileItemFactory<?>> factories) throws IOException {
		FileItemFactory<?> factory = factories.getIfAvailable();
		String location = multipart.getLocation();
		long threshold = multipart.getFileSizeThreshold().toBytes();
		if (factory != null) {
			Assert.state(!StringUtils.hasText(location) && threshold == 0,
					"A custom FileItemFactory cannot be combined with a multipart location or nonzero file-size-threshold");
			resolver.setFileItemFactory(factory);
			return;
		}
		resolver.setMaxInMemorySize(Math.toIntExact(threshold));
		if (StringUtils.hasText(location)) {
			resolver.setUploadTempDir(new FileSystemResource(location));
		}
	}

	private static final class FormDataMultipartResolver extends CommonsMultipartResolver {

		@Override
		public boolean isMultipart(HttpServletRequest request) {
			String contentType = request.getContentType();
			return contentType != null && super.isMultipart(request)
					&& MediaType.MULTIPART_FORM_DATA_VALUE.equalsIgnoreCase(contentType.split(";", 2)[0].trim());
		}

	}

}
