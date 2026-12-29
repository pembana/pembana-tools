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

package com.pembana.tools.font;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.jspecify.annotations.Nullable;

/**
 * Prepare a variable font and export static faces at specific design coordinates.
 *
 * <p>Use {@link #prepare(byte[])} to share the decoded font across conversions and threads.
 * Each call to {@link #instantiate(Map)} owns its result and variation state. No global
 * font cache is maintained.
 *
 * <pre class="code">
 * StaticFont font = StaticFont.prepare(woff2);
 * byte[] regular = font.instantiate(Map.of("wght", 400));
 * byte[] bold = font.instantiate(Map.of("wght", 700));
 * </pre>
 *
 * <p>For a single conversion use {@link #instantiate(byte[], Map)}. Loading uses
 * {@link FontLimits#DEFAULT} unless explicit limits are supplied. Use trusted
 * fonts even when setting smaller limits.
 *
 * @author Gunnar Hillert
 * @since 1.0
 * @see Axis
 */
public final class StaticFont {

	private final Tables tables;

	private final List<Axis> axes;


	private StaticFont(byte[] source, FontLimits limits, boolean snapshot) {
		requireArgument(source, "Source");
		requireArgument(limits, "Limits").checkInput(source.length);
		// Decoding WOFF2 already creates owned storage. Only SFNT views retain the input.
		if (Woff2Utils.matches(source)) {
			this.tables = Woff2Utils.decode(source, limits);
		}
		else {
			this.tables = new Tables(source, limits, snapshot);
		}
		if (this.tables.has("CFF2") == this.tables.has("glyf")) {
			throw new IllegalArgumentException("Expected variable TrueType or CFF2 outlines");
		}
		this.axes = VariationUtils.axes(this.tables.need("fvar"));
		if (this.axes.isEmpty()) {
			throw new IllegalArgumentException("Expected a variable font");
		}
	}

	/**
	 * Decode a variable font for repeated use with {@link FontLimits#DEFAULT}.
	 * <p>Modifying the source array after this method returns has no effect on the prepared
	 * font.
	 * @param source the contents of one variable WOFF2, TTF or OTF font
	 * @return a reusable, thread-safe exporter
	 * @throws IllegalArgumentException for invalid input or exceeded limits
	 */
	public static StaticFont prepare(byte[] source) {
		return prepare(source, FontLimits.DEFAULT);
	}

	/**
	 * Decode and retain a private copy of the font data within the supplied limits.
	 * @param source the contents of one variable WOFF2, TTF or OTF font
	 * @param limits byte limits applied once during preparation
	 * @return a reusable, thread-safe exporter
	 * @throws IllegalArgumentException for invalid inputs or exceeded limits
	 */
	public static StaticFont prepare(byte[] source, FontLimits limits) {
		return new StaticFont(source, limits, true);
	}

	/**
	 * Export a single face using the default advance widths.
	 * @param source the contents of one variable WOFF2, TTF or OTF font
	 * @param axes design coordinates keyed by four-character tags
	 * @return a new TTF or OTF byte array
	 * @throws IllegalArgumentException for invalid inputs or exceeded limits
	 * @throws IOException if writing the glyph data fails
	 * @see #prepare(byte[])
	 */
	public static byte[] instantiate(byte[] source, Map<String, ? extends Number> axes) throws IOException {
		return instantiate(source, axes, Advances.STATIC);
	}

	/**
	 * Export a single face with a specific horizontal advance policy.
	 * @param source the contents of one variable WOFF2, TTF or OTF font
	 * @param axes design coordinates keyed by four-character tags
	 * @param advances the preferred source of horizontal advances
	 * @return a new TTF or OTF byte array
	 * @throws IllegalArgumentException for invalid inputs or exceeded limits
	 * @throws IOException if writing the glyph data fails
	 */
	public static byte[] instantiate(byte[] source, Map<String, ? extends Number> axes, Advances advances)
			throws IOException {
		return instantiate(source, axes, advances, FontLimits.DEFAULT);
	}

	/**
	 * Load a font within the supplied limits and export a single face.
	 * @param source the contents of one variable WOFF2, TTF or OTF font
	 * @param axes design coordinates keyed by axis tag
	 * @param advances the preferred source of horizontal advances
	 * @param limits byte limits for loading the source
	 * @return a new TTF or OTF byte array
	 * @throws IllegalArgumentException for invalid inputs or exceeded limits
	 * @throws IOException if writing the glyph data fails
	 */
	public static byte[] instantiate(byte[] source, Map<String, ? extends Number> axes, Advances advances,
			FontLimits limits) throws IOException {
		return new StaticFont(source, limits, false).instantiate(axes, advances);
	}

	/**
	 * Return the available axes in font order.
	 * @return an unmodifiable map keyed by four-character tags such as {@code wght}
	 */
	public Map<String, Axis> getAxes() {
		Map<String, Axis> result = new LinkedHashMap<>();
		for (Axis axis : this.axes) {
			result.put(axis.tag(), axis);
		}
		return Collections.unmodifiableMap(result);
	}

	/**
	 * Return the file format produced by this exporter.
	 * @return the format dictated by the source outlines
	 */
	public OutputFormat getOutputFormat() {
		return this.tables.has("CFF2") ? OutputFormat.OPEN_TYPE_CFF : OutputFormat.TRUE_TYPE;
	}

	/**
	 * Export a face using the default advance widths.
	 * @param axes design coordinates, with defaults for omitted axes
	 * @return a new static font in the format reported by {@link #getOutputFormat()}
	 * @throws IllegalArgumentException for invalid coordinates or unsupported font data
	 * @throws IOException if writing the glyph data fails
	 */
	public byte[] instantiate(Map<String, ? extends Number> axes) throws IOException {
		return instantiate(axes, Advances.STATIC);
	}

	/**
	 * Export a face with a specific horizontal advance policy.
	 * <p>Supply an empty map for the default instance. Every call starts with the original
	 * font defaults.
	 * @param axes design coordinates, with defaults for omitted axes
	 * @param advances the preferred source of horizontal advances
	 * @return a new static font in the format reported by {@link #getOutputFormat()}
	 * @throws IllegalArgumentException for invalid inputs or unsupported font data
	 * @throws IOException if writing the glyph data fails
	 */
	public byte[] instantiate(Map<String, ? extends Number> axes, Advances advances) throws IOException {
		requireArgument(axes, "Axes");
		requireArgument(advances, "Advances");
		return export(new VariableFace(this.tables, this.axes, axes, advances));
	}

	private static <T> T requireArgument(@Nullable T value, String name) {
		if (value == null) {
			throw new IllegalArgumentException(name + " must not be null");
		}
		return value;
	}

	private static byte[] export(VariableFace face) throws IOException {
		TreeMap<String, byte[]> tables = new TreeMap<>();
		for (String tag : List.of("cmap", "OS/2", "head", "hhea", "post", "GSUB", "GPOS", "GDEF", "kern", "vhea",
				"BASE", "SVG ", "sbix", "CBDT", "CBLC", "EBDT", "EBLC", "EBSC")) {
			if (face.tables.has(tag)) {
				tables.put(tag, face.tables.copy(tag));
			}
		}
		for (String required : List.of("cmap", "OS/2", "head", "hhea", "post")) {
			face.tables.need(required);
		}
		StaticLayout.freeze(face.normalized, tables);
		StaticColor.freeze(face.tables, face.normalized, tables);
		String ps = writeStyle(face, tables);
		StaticMetrics metrics = new StaticMetrics(face);
		if (face.tables.has("CFF2")) {
			int[] widths = new int[face.glyphCount()];
			for (int i = 0; i < widths.length; i++) {
				widths[i] = face.advance(i, null);
			}
			StaticCffUtils.Result cff = StaticCffUtils.freeze(face.tables.need("CFF2"), face.normalized,
					face.tables.need("head").u16(18), widths, ps);
			tables.put("CFF ", cff.cff());
			tables.put("maxp", ByteBuffer.allocate(6).putInt(0x5000).putShort(unsigned(widths.length)).array());
			byte[] post = java.util.Arrays.copyOf(tables.get("post"), 32);
			ByteBuffer.wrap(post).putInt(0x30000);
			tables.put("post", post);
			for (int i = 0; i < widths.length; i++) {
				metrics.glyph(i, widths[i], cff.bounds()[i], null);
			}
		}
		else {
			TrueTypeGlyphUtils.write(face, tables, metrics);
		}
		metrics.finish(tables);
		return sfnt(tables);
	}

	static short signed(double x) {
		return signed(Math.round(x));
	}

	static short signed(long i) {
		if (i < Short.MIN_VALUE || i > Short.MAX_VALUE) {
			throw new IllegalArgumentException("int16 out of range");
		}
		return (short) i;
	}

	static short unsigned(long i) {
		if (i < 0 || i > 65535) {
			throw new IllegalArgumentException("uint16 out of range");
		}
		return (short) i;
	}

	private static String decimal(double value) {
		return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString().replace(".", "p");
	}

	private static String writeStyle(VariableFace face, Map<String, byte[]> tables) {
		double weight = face.weight();
		boolean italic = face.italic();
		writeStyleFlags(tables, (int) Math.round(weight), italic, face.axisValues().get("wdth"));
		String family = requireArgument(face.family(), "Font family name");
		String style = styleName(face.axisValues(), weight, italic);
		String full = family + " " + style;
		String ps = (family + "-" + style).replaceAll("[^a-zA-Z0-9-]", "");
		if (ps.length() > 63) {
			ps = ps.substring(0, 54) + "-" + Integer.toHexString(full.hashCode());
		}
		Map<Integer, String> names = retainedNames(face);
		names.putAll(Map.of(1, family, 2, style, 3, ps, 4, full, 6, ps, 16, family, 17, style));
		tables.put("name", nameTable(names));
		return ps;
	}

	private static String styleName(Map<String, Double> axes, double weight, boolean italic) {
		StringBuilder style = new StringBuilder();
		if (weight == 400) {
			style.append(italic ? "Italic" : "Regular");
		}
		else if (weight == 700) {
			style.append(italic ? "Bold Italic" : "Bold");
		}
		else {
			style.append('W').append(decimal(weight));
			if (italic) {
				style.append(" Italic");
			}
		}
		for (Map.Entry<String, Double> entry : axes.entrySet()) {
			if (!entry.getKey().equals("wght")) {
				style.append(' ').append(entry.getKey()).append(decimal(entry.getValue()));
			}
		}
		return style.toString();
	}

	private static void writeStyleFlags(Map<String, byte[]> tables, int weight, boolean italic, @Nullable Double width) {
		boolean bold = weight >= 700;
		ByteBuffer os = ByteBuffer.wrap(tables.get("OS/2"));
		os.putShort(4, unsigned(weight));
		if (width != null) {
			os.putShort(6, widthClass(width));
		}
		os.putShort(62,
				(short) ((os.getShort(62) & ~0x61) | (bold ? 32 : 0) | (italic ? 1 : 0) | ((bold || italic) ? 0 : 64)));
		ByteBuffer.wrap(tables.get("head")).putShort(44, (short) ((bold ? 1 : 0) | (italic ? 2 : 0)));
	}

	private static short widthClass(double width) {
		double[] standard = { 50, 62.5, 75, 87.5, 100, 112.5, 125, 150, 200 };
		int best = 0;
		for (int i = 1; i < standard.length; i++) {
			if (Math.abs(width - standard[i]) < Math.abs(width - standard[best])) {
				best = i;
			}
		}
		return unsigned(1L + best);
	}

	private static Map<Integer, String> retainedNames(VariableFace face) {
		TreeMap<Integer, String> names = new TreeMap<>();
		// Preserve labels used by CPAL palettes, GSUB stylistic sets and named parameters.
		Bytes src = face.tables.need("name");
		for (int i = 0; i < src.u16(2); i++) {
			int id = src.u16(12 + 12 * i);
			if (id >= 256 && !names.containsKey(id)) {
				String label = face.name(id);
				if (label != null) {
					names.put(id, label);
				}
			}
		}
		for (int id : new int[] { 0, 5, 7, 8, 9, 10, 11, 12, 13, 14 }) {
			String text = face.name(id);
			if (text != null) {
				names.put(id, text);
			}
		}
		return names;
	}

	private static byte[] nameTable(Map<Integer, String> names) {
		int base = 6 + 12 * names.size();
		int length = names.values().stream().mapToInt((text) -> 2 * text.length()).sum();
		ByteBuffer name = ByteBuffer.allocate(base + length);
		name.putShort((short) 0).putShort(unsigned(names.size())).putShort(unsigned(base));
		int pos = 0;
		for (Map.Entry<Integer, String> entry : names.entrySet()) {
			byte[] bytes = entry.getValue().getBytes(StandardCharsets.UTF_16BE);
			name.putShort((short) 3).putShort((short) 1).putShort((short) 0x409);
			name.putShort(unsigned(entry.getKey())).putShort(unsigned(bytes.length)).putShort(unsigned(pos));
			name.put(base + pos, bytes);
			pos += bytes.length;
		}
		return name.array();
	}

	private static int checksum(byte[] data) {
		int total = 0;
		for (int i = 0; i < data.length; i++) {
			total += (data[i] & 255) << (24 - 8 * (i % 4));
		}
		return total;
	}

	private static byte[] sfnt(Map<String, byte[]> tables) {
		int n = tables.size();
		int offset = 12 + 16 * n;
		long size = offset;
		for (byte[] data : tables.values()) {
			size += (data.length + 3L) & ~3L;
		}
		if (size > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("Exported font is too large");
		}
		ByteBuffer out = ByteBuffer.allocate((int) size);
		int log = 31 - Integer.numberOfLeadingZeros(n);
		int range = 16 << log;
		out.putInt(tables.containsKey("CFF ") ? 0x4F54544F : 0x10000)
			.putShort(unsigned(n))
			.putShort(unsigned(range))
			.putShort(unsigned(log))
			.putShort(unsigned(n * 16L - range));
		int head = 0;
		for (Map.Entry<String, byte[]> entry : tables.entrySet()) {
			byte[] data = entry.getValue();
			out.put(entry.getKey().getBytes(StandardCharsets.US_ASCII))
				.putInt(checksum(data))
				.putInt(offset)
				.putInt(data.length);
			out.put(offset, data);
			if ("head".equals(entry.getKey())) {
				head = offset;
			}
			offset += (data.length + 3) & ~3;
		}
		out.putInt(head + 8, 0xB1B0AFBA - checksum(out.array()));
		return out.array();
	}


	/**
	 * Choose how to resolve horizontal advance widths.
	 *
	 * @author Gunnar Hillert
	 */
	public enum Advances {

		/** Prefer varied TrueType phantom points for conventional static widths. */
		STATIC,

		/** Prefer the horizontal metrics variation table when available. */
		HVAR

	}


	/**
	 * Identify the output container and its outline format.
	 *
	 * @author Gunnar Hillert
	 */
	public enum OutputFormat {

		/** TrueType outlines. */
		TRUE_TYPE("ttf"),

		/** OpenType with static CFF1 outlines. */
		OPEN_TYPE_CFF("otf");

		private final String fileExtension;

		OutputFormat(String fileExtension) {
			this.fileExtension = fileExtension;
		}

		/**
		 * Return the recommended file extension.
		 * @return the lower-case extension without a leading dot
		 */
		public String getFileExtension() {
			return this.fileExtension;
		}

	}

}
