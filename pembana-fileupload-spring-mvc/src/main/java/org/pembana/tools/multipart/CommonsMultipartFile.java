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
 * Copyright 2002-2020 the original author or authors.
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
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import org.apache.commons.fileupload2.core.DiskFileItem;
import org.apache.commons.fileupload2.core.FileItem;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.jspecify.annotations.Nullable;
import org.springframework.util.Assert;
import org.springframework.web.multipart.MultipartFile;

/**
 * Spring view of a staged FileUpload item for the current request.
 * This class does not implement {@code Serializable}. To keep the contents
 * beyond request cleanup, use {@link #transferTo(Path)} to copy them to
 * application-managed storage before the request completes.
 *
 * @author Trevor D. Cook
 * @author Juergen Hoeller
 * @author Gunnar Hillert
 * @since 1.0
 */
public class CommonsMultipartFile implements MultipartFile {

	/** Logger available to subclasses. */
	@SuppressWarnings("unused") // Retained for subclasses migrating from Spring 5.3.
	protected static final Log logger = LogFactory.getLog(CommonsMultipartFile.class);

	/** The backing FileUpload item. */
	private final FileItem<?> fileItem;

	/** Original size in bytes, retained after a move. */
	private final long size;

	/** Whether the client filename retains its path. */
	private boolean preserveFilename;

	/**
	 * Wrap a fully parsed file.
	 * @param fileItem the staged upload
	 */
	public CommonsMultipartFile(FileItem<?> fileItem) {
		Assert.notNull(fileItem, "FileItem must not be null");
		this.fileItem = fileItem;
		this.size = fileItem.getSize();
	}

	/**
	 * Return the underlying item, valid during request processing.
	 * @return the item supplied to the constructor
	 */
	@SuppressWarnings("java:S1452") // The storage factory determines the backing item type.
	public final FileItem<?> getFileItem() {
		return this.fileItem;
	}

	/**
	 * Select whether to retain directory components in the client filename.
	 * @param preserveFilename true to retain them (default false)
	 */
	public void setPreserveFilename(boolean preserveFilename) {
		this.preserveFilename = preserveFilename;
	}

	@Override
	public String getName() {
		return this.fileItem.getFieldName();
	}

	@Override
	public String getOriginalFilename() {
		String filename = this.fileItem.getName();
		if (filename == null) {
			return "";
		}
		if (this.preserveFilename) {
			return filename;
		}
		int separator = Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\'));
		return filename.substring(separator + 1);
	}

	@Override
	public @Nullable String getContentType() {
		return this.fileItem.getContentType();
	}

	@Override
	public boolean isEmpty() {
		return this.size == 0;
	}

	@Override
	public long getSize() {
		return this.size;
	}

	@Override
	public byte[] getBytes() throws IOException {
		try (InputStream input = getInputStream()) {
			return input.readAllBytes();
		}
	}

	@Override
	public InputStream getInputStream() throws IOException {
		Assert.state(isAvailable(), "File has been moved or deleted");
		return this.fileItem.getInputStream();
	}

	@Override
	public void transferTo(File dest) throws IOException {
		Assert.state(isAvailable(), "File has been moved or deleted");
		this.fileItem.write(dest.toPath());
	}

	@Override
	public void transferTo(Path dest) throws IOException {
		try (InputStream input = getInputStream()) {
			Files.copy(input, dest, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	/**
	 * Check that storage remains available after a possible move.
	 * @return whether the item can still be read
	 */
	protected boolean isAvailable() {
		if (this.fileItem.isInMemory()) {
			return true;
		}
		if (this.fileItem instanceof DiskFileItem disk) {
			Path path = disk.getPath();
			return path != null && Files.exists(path);
		}
		return this.fileItem.getSize() == this.size;
	}

	/**
	 * Describe the backing storage for diagnostics.
	 * @return a description that also works for items without local paths
	 */
	public String getStorageDescription() {
		if (this.fileItem.isInMemory()) {
			return "in memory";
		}
		if (this.fileItem instanceof DiskFileItem disk) {
			return "at [" + disk.getPath() + "]";
		}
		return "in " + this.fileItem.getClass().getSimpleName();
	}

	@Override
	public String toString() {
		return "MultipartFile[field=\"" + getName() + "\", filename=" + getOriginalFilename() + ", contentType="
				+ getContentType() + ", size=" + this.size + "]";
	}

}
