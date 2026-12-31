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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import jakarta.servlet.ServletContext;
import org.apache.commons.fileupload2.core.DiskFileItem;
import org.apache.commons.fileupload2.core.DiskFileItemFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockMultipartHttpServletRequest;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.multipart.MultipartFile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Verify disk storage thresholds, file transfers and cleanup.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class StorageTests {

	private final CommonsMultipartResolver resolver = new CommonsMultipartResolver();

	@TempDir
	Path directory;

	@Test
	void respectsServletAndExplicitDirectoriesAndThresholds() throws IOException {
		var standalone = new CommonsMultipartResolver(servletContext());
		assertThreshold(standalone, DiskFileItemFactory.DEFAULT_THRESHOLD, this.directory);
		Path explicit = this.directory.resolve("custom");
		standalone.setUploadTempDir(new FileSystemResource(explicit));
		standalone.setMaxInMemorySize(4);
		standalone.setServletContext(servletContext());
		assertThreshold(standalone, 4, explicit);
		standalone.setMaxInMemorySize(0);
		var parsed = standalone.resolveMultipart(new UploadRequest(UploadRequest.file("") + UploadRequest.file("a")));
		assertThat(item(parsed.getFiles("images").getFirst()).isInMemory()).isTrue();
		assertThat(item(parsed.getFiles("images").getLast()).isInMemory()).isFalse();
		standalone.cleanupMultipart(parsed);
		standalone.setMaxInMemorySize(-1);
		var empty = standalone.resolveMultipart(new UploadRequest(UploadRequest.file("")));
		assertThat(item(empty.getFiles("images").getFirst()).getPath()).exists();
		standalone.cleanupMultipart(empty);
		assertThat(explicit).isEmptyDirectory();
	}

	private void assertThreshold(CommonsMultipartResolver candidate, int threshold, Path dir) {
		String value = "x".repeat(threshold);
		var request = new UploadRequest(UploadRequest.file(value.substring(1)) + UploadRequest.file(value)
				+ UploadRequest.file(value + "x"));
		var parsed = candidate.resolveMultipart(request);
		var files = parsed.getFiles("images");
		assertThat(item(files.getFirst()).isInMemory()).isTrue();
		assertThat(item(files.get(1)).getPath()).exists().hasParent(dir);
		assertThat(item(files.getLast()).getPath()).exists().hasParent(dir);
		assertThat(dir).isDirectoryContaining("glob:**/*.tmp");
		candidate.cleanupMultipart(parsed);
		assertThat(dir).isEmptyDirectory();
	}

	private DiskFileItem item(MultipartFile file) {
		return (DiskFileItem) ((CommonsMultipartFile) file).getFileItem();
	}

	@Test
	void cleansOnlyCommonsFilesInAMixedRequest() throws IOException {
		this.resolver.setUploadTempDir(new FileSystemResource(this.directory));
		this.resolver.setMaxInMemorySize(1);
		var parsed = this.resolver.resolveMultipart(new UploadRequest(UploadRequest.file("one")));
		var staged = parsed.getFiles("images").getFirst();
		Path path = item(staged).getPath();
		assertThat(path).exists();
		var other = new MockMultipartFile("images", "two".getBytes(StandardCharsets.UTF_8));
		var mixed = new MockMultipartHttpServletRequest();
		mixed.addFile(other);
		mixed.addFile(staged);
		this.resolver.cleanupMultipart(mixed);
		assertThat(path).doesNotExist();
		assertThat(other.getBytes()).asString(StandardCharsets.UTF_8).isEqualTo("two");
	}

	@Test
	void copiesToPathAndMovesDiskItemToFileWithoutDeletingDestination() throws IOException {
		this.resolver.setMaxInMemorySize(1);
		this.resolver.setUploadTempDir(new FileSystemResource(this.directory));
		var parsed = this.resolver.resolveMultipart(new UploadRequest(UploadRequest.file("one")));
		var file = (CommonsMultipartFile) parsed.getFiles("images").getFirst();
		assertThat(file.getStorageDescription()).contains(this.directory.toString());
		assertThat(file.toString()).contains("images", "file.txt", "size=3");
		Path destination = Files.writeString(this.directory.resolve("saved"), "previous contents");
		assertThatIOException().isThrownBy(() -> file.transferTo(this.directory.resolve("missing/child")));
		file.transferTo(destination);
		assertThat(destination).hasContent("one");
		assertThat(file.getBytes()).asString(StandardCharsets.UTF_8).isEqualTo("one");
		file.transferTo(destination.toFile());
		assertThatIllegalStateException().isThrownBy(file::getBytes);
		assertThatIllegalStateException().isThrownBy(file::getInputStream);
		assertThatIllegalStateException().isThrownBy(() -> file.transferTo(destination));
		assertThatIllegalStateException().isThrownBy(() -> file.transferTo(destination.toFile()));
		this.resolver.cleanupMultipart(parsed);
		assertThat(destination).hasContent("one");
		try (var entries = Files.list(this.directory)) {
			assertThat(entries).containsExactly(destination);
		}
	}

	@Test
	void stripsClientPathsUnlessExplicitlyPreserved() {
		for (String name : new String[] { "/tmp/photo", "C:\\tmp\\photo", "photo", "" }) {
			var request = new UploadRequest(UploadRequest.part("images", "; filename=\"" + name + "\"", ""));
			var parsed = this.resolver.resolveMultipart(request);
			var file = (CommonsMultipartFile) parsed.getFiles("images").getFirst();
			assertThat(file.getOriginalFilename()).isEqualTo(name.isEmpty() ? "" : "photo");
			assertThat(file.getStorageDescription()).isEqualTo("in memory");
			file.setPreserveFilename(true);
			assertThat(file.getOriginalFilename()).isEqualTo(name);
			this.resolver.cleanupMultipart(parsed);
		}
	}

	private MockServletContext servletContext() {
		MockServletContext context = new MockServletContext();
		context.setAttribute(ServletContext.TEMPDIR, this.directory.toFile());
		return context;
	}

}
