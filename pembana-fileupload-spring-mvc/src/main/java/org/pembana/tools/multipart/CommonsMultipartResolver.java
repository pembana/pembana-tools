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
 * Copyright 2002-2021 the original author or authors.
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

import java.io.File;
import java.util.List;
import java.util.Set;

import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.fileupload2.core.AbstractFileUpload;
import org.apache.commons.fileupload2.core.FileItem;
import org.apache.commons.fileupload2.core.FileItemFactory;
import org.apache.commons.fileupload2.core.FileUploadException;
import org.apache.commons.fileupload2.core.FileUploadFileCountLimitException;
import org.apache.commons.fileupload2.core.FileUploadSizeException;
import org.apache.commons.fileupload2.jakarta.servlet6.JakartaServletFileUpload;
import org.apache.commons.fileupload2.jakarta.servlet6.JakartaServletRequestContext;
import org.jspecify.annotations.Nullable;
import org.springframework.util.Assert;
import org.springframework.web.context.ServletContextAware;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.multipart.MultipartResolver;
import org.springframework.web.multipart.support.AbstractMultipartHttpServletRequest;
import org.springframework.web.multipart.support.DefaultMultipartHttpServletRequest;

/**
 * Spring MVC multipart resolver backed by Apache Commons FileUpload 2.
 * Register as {@code multipartResolver} for the dispatcher servlet. Configure
 * storage, limits and progress before serving requests. Standalone callers
 * must invoke {@link #cleanupMultipart} when processing finishes.
 *
 * @author Trevor D. Cook
 * @author Juergen Hoeller
 * @author Gunnar Hillert
 * @since 1.0
 */
public class CommonsMultipartResolver extends CommonsFileUploadSupport implements MultipartResolver, ServletContextAware {

	private boolean resolveLazily;

	private Set<String> supportedMethods = Set.of("POST");

	/**
	 * Create a resolver for bean registration.
	 */
	public CommonsMultipartResolver() {
	}

	/**
	 * Create a standalone resolver using the servlet's temporary directory.
	 * @param servletContext the host application context
	 */
	public CommonsMultipartResolver(ServletContext servletContext) {
		setServletContext(servletContext);
	}

	/**
	 * Defer parsing until a file or multipart parameter is requested.
	 * @param resolveLazily true to defer parsing (default false)
	 */
	public void setResolveLazily(boolean resolveLazily) {
		this.resolveLazily = resolveLazily;
	}

	/**
	 * Replace the methods recognized by {@link #isMultipart}. By default only
	 * POST is recognized. Endpoint authorization remains the caller's responsibility.
	 * @param supportedMethods complete set of HTTP method names
	 */
	public void setSupportedMethods(String... supportedMethods) {
		this.supportedMethods = Set.copyOf(List.of(supportedMethods));
	}

	@Override
	protected JakartaServletFileUpload<?, ?> newFileUpload(FileItemFactory<?> fileItemFactory) {
		return new JakartaServletFileUpload<>(fileItemFactory);
	}

	@Override
	public void setServletContext(ServletContext servletContext) {
		if (servletContext.getAttribute(ServletContext.TEMPDIR) instanceof File directory) {
			setServletTempDir(directory.toPath());
		}
	}

	@Override
	public boolean isMultipart(HttpServletRequest request) {
		return this.supportedMethods.contains(request.getMethod())
				&& AbstractFileUpload.isMultipartContent(new JakartaServletRequestContext(request));
	}

	@Override
	public MultipartHttpServletRequest resolveMultipart(HttpServletRequest request) throws MultipartException {
		Assert.notNull(request, "Request must not be null");
		if (this.resolveLazily) {
			return new DefaultMultipartHttpServletRequest(request) {

				private @Nullable MultipartException failure;

				@Override
				protected void initializeMultipart() {
					if (this.failure != null) {
						throw this.failure;
					}
					try {
						MultipartParsingResult result = parseRequest(request);
						setMultipartParameters(result.getMultipartParameters());
						setMultipartParameterContentTypes(result.getMultipartParameterContentTypes());
						setMultipartFiles(result.getMultipartFiles());
					}
					catch (MultipartException ex) {
						this.failure = ex;
						throw ex;
					}
				}

			};
		}
		MultipartParsingResult result = parseRequest(request);
		return new DefaultMultipartHttpServletRequest(request, result.getMultipartFiles(),
				result.getMultipartParameters(), result.getMultipartParameterContentTypes());
	}

	/**
	 * Parse the request and release items that are no longer needed after conversion.
	 * @param request the unconsumed servlet request
	 * @return fields and staged uploads for Spring
	 * @throws MultipartException on a parsing, storage or conversion failure
	 */
	protected MultipartParsingResult parseRequest(HttpServletRequest request) throws MultipartException {
		try {
			String encoding = determineEncoding(request);
			List<? extends FileItem<?>> items = prepareFileUpload(encoding).parseRequest(request);
			boolean converted = false;
			try {
				MultipartParsingResult result = parseFileItems(items, encoding);
				converted = true;
				return result;
			}
			finally {
				for (FileItem<?> item : items) {
					if (!converted || item.isFormField()) {
						deleteItem(item);
					}
				}
			}
		}
		catch (FileUploadFileCountLimitException ex) {
			// FileUpload models the number of items as a size, but the unit is not bytes.
			throw new MultipartException("Too many multipart items", ex);
		}
		catch (FileUploadSizeException ex) {
			throw new MaxUploadSizeExceededException(ex.getPermitted(), ex);
		}
		catch (MultipartException ex) {
			throw ex;
		}
		catch (FileUploadException | RuntimeException ex) {
			throw new MultipartException("Failed to parse multipart servlet request", ex);
		}
	}

	/**
	 * Determine the encoding of multipart headers and the fallback for fields.
	 * @param request the current request
	 * @return the request encoding or the configured default
	 */
	protected String determineEncoding(HttpServletRequest request) {
		String encoding = request.getCharacterEncoding();
		return (encoding != null) ? encoding : getDefaultEncoding();
	}

	@Override
	public void cleanupMultipart(MultipartHttpServletRequest request) {
		if (request instanceof AbstractMultipartHttpServletRequest multipart && !multipart.isResolved()) {
			return;
		}
		try {
			cleanupFileItems(request.getMultiFileMap());
		}
		catch (RuntimeException ex) {
			this.logger.warn("Failed to clean up multipart request", ex);
		}
	}

}
