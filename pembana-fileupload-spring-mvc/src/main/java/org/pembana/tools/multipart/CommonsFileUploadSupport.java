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
 * Copyright 2002-2023 the original author or authors.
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
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.fileupload2.core.DiskFileItemFactory;
import org.apache.commons.fileupload2.core.FileItem;
import org.apache.commons.fileupload2.core.FileItemFactory;
import org.apache.commons.fileupload2.core.ProgressListener;
import org.apache.commons.fileupload2.jakarta.servlet6.JakartaServletFileUpload;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.WebUtils;

/**
 * Shared configuration and conversion support for Apache Commons FileUpload 2.
 * Finish configuring the resolver before publishing it to request threads.
 * Storage changes rebuild the parser because the default factory is immutable.
 *
 * @author Juergen Hoeller
 * @author Gunnar Hillert
 * @since 1.0
 */
public abstract class CommonsFileUploadSupport {

	/** Logger available to subclasses. */
	protected final Log logger = LogFactory.getLog(getClass());

	private @Nullable JakartaServletFileUpload<?, ?> fileUpload;

	private @Nullable FileItemFactory<?> customFactory;

	private @Nullable Integer threshold;

	private @Nullable Path uploadTempDir;

	private @Nullable Path servletTempDir;

	private boolean preserveFilename;

	/**
	 * Create support with FileUpload's default storage and size settings.
	 */
	protected CommonsFileUploadSupport() {
	}

	/**
	 * Return the active storage factory.
	 * @return the factory for fields and files
	 */
	@SuppressWarnings("java:S1452") // The configured storage determines the item type.
	public FileItemFactory<?> getFileItemFactory() {
		return getFileUpload().getFileItemFactory();
	}

	/**
	 * Configure custom storage for every part. The factory must support concurrent
	 * use and its items must release only temporary data on deletion.
	 * @param factory the application's storage factory
	 */
	public void setFileItemFactory(FileItemFactory<?> factory) {
		Assert.notNull(factory, "FileItemFactory must not be null");
		Assert.state(this.threshold == null && !isUploadTempDirSpecified(),
				"Cannot combine a custom FileItemFactory with maxInMemorySize or uploadTempDir");
		this.customFactory = factory;
		refreshStorage();
	}

	/**
	 * Return the shared parser. Customize it after configuring storage and before
	 * accepting requests, for example to set a maximum number of parts.
	 * @return the configured parser
	 */
	@SuppressWarnings("java:S1452") // The parser uses the application's choice of factory and item type.
	public synchronized JakartaServletFileUpload<?, ?> getFileUpload() {
		if (this.fileUpload == null) {
			this.fileUpload = newFileUpload(storageFactory());
		}
		return this.fileUpload;
	}

	/**
	 * Limit the declared request length or, when unknown, the bytes consumed by
	 * the parser including multipart framing.
	 * @param maxUploadSize bytes, or -1 for unlimited
	 */
	public void setMaxUploadSize(long maxUploadSize) {
		Assert.isTrue(maxUploadSize >= -1, "maxUploadSize must be at least -1");
		getFileUpload().setMaxSize(maxUploadSize);
	}

	/**
	 * Limit each item, including form fields.
	 * @param maxUploadSizePerFile bytes, or -1 for unlimited
	 */
	public void setMaxUploadSizePerFile(long maxUploadSizePerFile) {
		Assert.isTrue(maxUploadSizePerFile >= -1, "maxUploadSizePerFile must be at least -1");
		getFileUpload().setMaxFileSize(maxUploadSizePerFile);
	}

	/**
	 * Set the default disk factory's memory threshold.
	 * @param maxInMemorySize threshold in bytes, or -1 to create even empty files on disk
	 */
	public void setMaxInMemorySize(int maxInMemorySize) {
		Assert.state(this.customFactory == null, "maxInMemorySize requires the default FileItemFactory");
		Assert.isTrue(maxInMemorySize >= -1, "maxInMemorySize must be at least -1");
		this.threshold = maxInMemorySize;
		refreshStorage();
	}

	/**
	 * Set the fallback for headers and text fields when the request has no encoding.
	 * @param defaultEncoding the charset name
	 */
	public void setDefaultEncoding(String defaultEncoding) {
		getFileUpload().setHeaderCharset(Charset.forName(defaultEncoding));
	}

	/**
	 * Obtain the fallback encoding.
	 * @return the configured charset name or ISO-8859-1
	 */
	protected String getDefaultEncoding() {
		Charset charset = getFileUpload().getHeaderCharset();
		return (charset != null) ? charset.name() : WebUtils.DEFAULT_CHARACTER_ENCODING;
	}

	/**
	 * Set an application-controlled directory for temporary items.
	 * @param uploadTempDir a directory on the local filesystem
	 * @throws IOException if the directory cannot be resolved or created
	 */
	public void setUploadTempDir(Resource uploadTempDir) throws IOException {
		Assert.state(this.customFactory == null, "uploadTempDir requires the default FileItemFactory");
		this.uploadTempDir = Files.createDirectories(uploadTempDir.getFile().toPath());
		refreshStorage();
	}

	/**
	 * Check whether the caller explicitly chose a temporary directory.
	 * @return true if set through {@link #setUploadTempDir}
	 */
	protected boolean isUploadTempDirSpecified() {
		return this.uploadTempDir != null;
	}

	void setServletTempDir(Path path) {
		this.servletTempDir = path;
		if (this.customFactory != null || isUploadTempDirSpecified()) {
			return;
		}
		refreshStorage();
	}

	/**
	 * Control path handling for client-supplied filenames. Always choose a separate,
	 * trusted destination for transfers.
	 * @param preserveFilename true to retain path components
	 */
	public void setPreserveFilename(boolean preserveFilename) {
		this.preserveFilename = preserveFilename;
	}

	/**
	 * Observe bytes consumed by the parser. Use a thread-safe listener or a
	 * request-scoped proxy when sharing a resolver.
	 * @param listener the listener, or null to disable notifications
	 */
	public void setProgressListener(@Nullable ProgressListener listener) {
		getFileUpload().setProgressListener(listener);
	}

	private FileItemFactory<?> storageFactory() {
		return (this.customFactory != null) ? this.customFactory : newFileItemFactory();
	}

	private void refreshStorage() {
		if (this.fileUpload != null) {
			this.fileUpload = copyParser(this.fileUpload, storageFactory());
		}
	}

	/**
	 * Build the default storage factory. An explicitly supplied factory takes precedence.
	 * @return a factory configured for the current threshold and temporary directory
	 */
	@SuppressWarnings("java:S1452") // Subclasses may supply a factory for a different item type.
	protected FileItemFactory<?> newFileItemFactory() {
		DiskFileItemFactory.Builder builder = DiskFileItemFactory.builder();
		if (this.threshold != null) {
			builder.setThreshold(this.threshold);
		}
		Path path = (this.uploadTempDir != null) ? this.uploadTempDir : this.servletTempDir;
		if (path != null) {
			builder.setPath(path);
		}
		return builder.get();
	}

	/**
	 * Create a parser for the given storage implementation.
	 * @param fileItemFactory the factory for all parsed items
	 * @return a new parser
	 */
	@SuppressWarnings("java:S1452") // The supplied factory determines the parser's type arguments.
	protected abstract JakartaServletFileUpload<?, ?> newFileUpload(FileItemFactory<?> fileItemFactory);

	private JakartaServletFileUpload<?, ?> copyParser(JakartaServletFileUpload<?, ?> source, FileItemFactory<?> factory) {
		JakartaServletFileUpload<?, ?> copy = newFileUpload(factory);
		copy.setMaxSize(source.getMaxSize());
		copy.setMaxFileSize(source.getMaxFileSize());
		copy.setMaxFileCount(source.getMaxFileCount());
		copy.setMaxPartHeaderSize(source.getMaxPartHeaderSize());
		copy.setProgressListener(source.getProgressListener());
		copy.setHeaderCharset(source.getHeaderCharset());
		return copy;
	}

	/**
	 * Select a parser without mutating the shared parser during a request.
	 * @param encoding the request's header encoding
	 * @return the shared parser or a request-specific copy
	 */
	@SuppressWarnings("java:S1452") // Request-specific parsers retain the configured storage types.
	protected JakartaServletFileUpload<?, ?> prepareFileUpload(@Nullable String encoding) {
		JakartaServletFileUpload<?, ?> parser = getFileUpload();
		if (encoding != null) {
			Charset charset = Charset.forName(encoding);
			if (!charset.equals(parser.getHeaderCharset())) {
				parser = copyParser(parser, parser.getFileItemFactory());
				parser.setHeaderCharset(charset);
			}
		}
		return parser;
	}

	/**
	 * Convert staged items to Spring files and decoded request parameters.
	 * @param fileItems items in wire order
	 * @param encoding fallback charset for text fields
	 * @return the multipart request contents
	 */
	protected MultipartParsingResult parseFileItems(List<? extends FileItem<?>> fileItems, String encoding) {
		MultiValueMap<String, MultipartFile> files = new LinkedMultiValueMap<>();
		MultiValueMap<String, String> fields = new LinkedMultiValueMap<>();
		Map<String, String> types = new LinkedHashMap<>();
		for (FileItem<?> item : fileItems) {
			if (item.isFormField()) {
				String name = item.getFieldName();
				String type = item.getContentType();
				// Spring exposes one content type per name, from the final occurrence.
				if (type != null) {
					types.put(name, type);
				}
				else {
					types.remove(name);
				}
				fields.add(name, readField(item, type, encoding));
			}
			else {
				CommonsMultipartFile file = createMultipartFile(item);
				files.add(file.getName(), file);
			}
		}
		Map<String, String[]> parameters = new LinkedHashMap<>();
		fields.forEach((name, values) -> parameters.put(name, values.toArray(String[]::new)));
		return new MultipartParsingResult(files, parameters, types);
	}

	private String readField(FileItem<?> item, @Nullable String type, String encoding) {
		try {
			if (item.getSize() == 0) {
				return "";
			}
			Charset charset = (type != null && !type.isBlank()) ? MediaType.parseMediaType(type).getCharset() : null;
			return item.getString((charset != null) ? charset : Charset.forName(encoding));
		}
		catch (IOException | IllegalArgumentException ex) {
			throw new MultipartException("Failed to decode multipart field", ex);
		}
	}

	/**
	 * Wrap a staged item.
	 * @param fileItem the file to expose to Spring
	 * @return the configured wrapper
	 */
	protected CommonsMultipartFile createMultipartFile(FileItem<?> fileItem) {
		CommonsMultipartFile file = new CommonsMultipartFile(fileItem);
		file.setPreserveFilename(this.preserveFilename);
		return file;
	}

	/**
	 * Release the temporary files after request processing.
	 * @param multipartFiles files returned to Spring
	 */
	protected void cleanupFileItems(MultiValueMap<String, MultipartFile> multipartFiles) {
		for (List<MultipartFile> files : multipartFiles.values()) {
			for (MultipartFile file : files) {
				if (file instanceof CommonsMultipartFile upload) {
					deleteItem(upload.getFileItem());
				}
			}
		}
	}

	void deleteItem(FileItem<?> item) {
		try {
			item.delete();
		}
		catch (IOException | RuntimeException ex) {
			this.logger.warn("Failed to delete a temporary multipart item", ex);
		}
	}

	/**
	 * Files, parameter values and field content types used to initialize a request.
	 */
	@SuppressWarnings("ClassCanBeRecord") // Preserve the extensible Spring 5.3 type and its getters.
	protected static class MultipartParsingResult {

		private final MultiValueMap<String, MultipartFile> multipartFiles;

		private final Map<String, String[]> multipartParameters;

		private final Map<String, String> multipartParameterContentTypes;

		/**
		 * Collect the three views of a parsed request.
		 * @param files files grouped by field name
		 * @param parameters decoded values in submission order
		 * @param types supplied content types for text fields
		 */
		public MultipartParsingResult(MultiValueMap<String, MultipartFile> files, Map<String, String[]> parameters,
				Map<String, String> types) {
			this.multipartFiles = files;
			this.multipartParameters = parameters;
			this.multipartParameterContentTypes = types;
		}

		/**
		 * Return the uploaded files.
		 * @return files by name
		 */
		public MultiValueMap<String, MultipartFile> getMultipartFiles() {
			return this.multipartFiles;
		}

		/**
		 * Return the decoded fields.
		 * @return values by name
		 */
		public Map<String, String[]> getMultipartParameters() {
			return this.multipartParameters;
		}

		/**
		 * Return the content types of the decoded fields.
		 * @return supplied types by name
		 */
		public Map<String, String> getMultipartParameterContentTypes() {
			return this.multipartParameterContentTypes;
		}

	}

}
