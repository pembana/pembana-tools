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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.commons.fileupload2.core.FileItem;
import org.apache.commons.fileupload2.core.FileItemFactory;
import org.apache.commons.fileupload2.core.FileItemHeaders;
import org.jspecify.annotations.Nullable;

/**
 * Simulate a storage service with no local path and record all deletion attempts.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
final class TestStorage implements FileItemFactory<TestStorage.Item> {

	private final List<Item> items = new ArrayList<>();

	List<Item> items() {
		return this.items;
	}

	@Override
	@SuppressWarnings("unchecked")
	public Builder fileItemBuilder() {
		return new Builder();
	}

	final class Builder extends AbstractFileItemBuilder<Item, Builder> {

		@Override
		public Item get() {
			Item item = new Item(this);
			TestStorage.this.items.add(item);
			return item;
		}

	}

	static final class Item implements FileItem<Item> {

		private final ByteArrayOutputStream content = new ByteArrayOutputStream();

		private final @Nullable String name;

		private final @Nullable String type;

		private String field;

		private boolean formField;

		private FileItemHeaders headers;

		private int deletions;

		private boolean failDeletion;

		Item(Builder builder) {
			this.name = builder.getFileName();
			this.type = builder.getContentType();
			this.field = builder.getFieldName();
			this.formField = builder.isFormField();
			this.headers = builder.getFileItemHeaders();
		}

		void failDeletion() {
			this.failDeletion = true;
		}

		int deletions() {
			return this.deletions;
		}

		@Override
		public Item delete() throws IOException {
			this.deletions++;
			if (this.failDeletion) {
				throw new IOException("Deletion failed");
			}
			this.content.reset();
			return this;
		}

		@Override
		public byte[] get() {
			return this.content.toByteArray();
		}

		@Override
		public @Nullable String getContentType() {
			return this.type;
		}

		@Override
		public String getFieldName() {
			return this.field;
		}

		@Override
		public InputStream getInputStream() {
			return new ByteArrayInputStream(get());
		}

		@Override
		public @Nullable String getName() {
			return this.name;
		}

		@Override
		public OutputStream getOutputStream() {
			return this.content;
		}

		@Override
		public long getSize() {
			return this.content.size();
		}

		@Override
		public String getString() {
			return getString(StandardCharsets.UTF_8);
		}

		@Override
		public String getString(Charset charset) {
			return this.content.toString(charset);
		}

		@Override
		public boolean isFormField() {
			return this.formField;
		}

		@Override
		public boolean isInMemory() {
			return false;
		}

		@Override
		public Item setFieldName(String name) {
			this.field = name;
			return this;
		}

		@Override
		public Item setFormField(boolean state) {
			this.formField = state;
			return this;
		}

		@Override
		public Item write(Path path) throws IOException {
			Files.write(path, get());
			return this;
		}

		@Override
		public FileItemHeaders getHeaders() {
			return this.headers;
		}

		@Override
		public Item setHeaders(FileItemHeaders headers) {
			this.headers = headers;
			return this;
		}

	}

}
