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
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.jspecify.annotations.Nullable;

/**
 * Prepare a variable font and export static faces at specific design coordinates.
 *
 * <p>For most conversions, use the fluent builder. Prepare a trusted font with
 * {@link #prepare(byte[])}, {@link #prepare(InputStream)} or {@link #prepare(Path)}.
 * Call {@link #style()} to select a face and {@link StyleBuilder#build()} to
 * export it as a new byte array.
 *
 * <pre class="code">
 * StaticFont font = StaticFont.prepare(woff2);
 * byte[] regular = font.style().weight(FontWeight.REGULAR).build();
 * byte[] bold = font.style().weight(FontWeight.BOLD).build();
 * </pre>
 *
 * <p>Share the prepared font across threads and create a separate builder for
 * each face. Check {@link #getAxes()} for supported settings. If you already
 * have a coordinate map, pass it to {@link #instantiate(Map)}.
 *
 * <p>Loading uses {@link FontLimits#DEFAULT} unless explicit limits are supplied.
 * Use trusted fonts even when setting smaller limits.
 *
 * @author Gunnar Hillert
 * @since 1.0
 * @see StyleBuilder
 * @see FontWeight
 * @see Axis
 * @see AxisTags
 * @see FontFormatException
 */
public final class StaticFont {

	/** Argument name shared by byte array, stream and path validation. */
	private static final String SOURCE_ARGUMENT = "Source";

	/** Argument name used when validating explicit font loading limits. */
	private static final String LIMITS_ARGUMENT = "Limits";

	/** Decoded font tables shared by all conversions of this source. */
	private final Tables tables;

	/** Adjustable properties, such as weight and width, in the order the font uses them. */
	private final List<Axis> axes;


	/**
	 * Load the tables and check that the font offers adjustable outlines. Reusable fonts must
	 * keep their own bytes so later changes to the caller's array cannot affect them.
	 * @param source variable WOFF2, TTF or OTF data
	 * @param limits input and decoded size limits
	 * @param snapshot whether to copy uncompressed input owned by the caller
	 */
	private StaticFont(byte[] source, FontLimits limits, boolean snapshot) {
		requireArgument(source, SOURCE_ARGUMENT);
		requireArgument(limits, LIMITS_ARGUMENT).checkInput(source.length);
		// Decoding WOFF2 already creates owned storage. Only SFNT views retain the input.
		boolean woff2 = Woff2Utils.matches(source);
		try {
			this.tables = woff2 ? Woff2Utils.decode(source, limits) : new Tables(source, limits, snapshot);
			if (this.tables.has("CFF2") == this.tables.has("glyf")) {
				throw new IllegalArgumentException("Expected variable TrueType or CFF2 outlines");
			}
		}
		catch (RuntimeException ex) {
			throw FontFormatException.at(woff2 ? FontFormatException.Stage.WOFF2 : FontFormatException.Stage.SFNT,
					null, ex);
		}
		try {
			this.axes = VariationUtils.axes(this.tables.need("fvar"));
			if (this.axes.isEmpty()) {
				throw new IllegalArgumentException("Expected a variable font");
			}
		}
		catch (RuntimeException ex) {
			throw FontFormatException.at(FontFormatException.Stage.VARIATIONS, "fvar", ex);
		}
	}

	/**
	 * Decode a variable font for repeated use with {@link FontLimits#DEFAULT}.
	 * <p>Modifying the source array after this method returns has no effect on the prepared
	 * font.
	 * @param source the contents of one variable WOFF2, TTF or OTF font
	 * @return a reusable, thread-safe exporter
	 * @throws FontFormatException for malformed or unsupported font data
	 * @throws IllegalArgumentException for invalid arguments or exceeded limits
	 * @see #style()
	 */
	public static StaticFont prepare(byte[] source) {
		return prepare(source, FontLimits.DEFAULT);
	}

	/**
	 * Decode and retain a private copy of the font data within the supplied limits.
	 * @param source the contents of one variable WOFF2, TTF or OTF font
	 * @param limits byte limits applied once during preparation
	 * @return a reusable, thread-safe exporter
	 * @throws FontFormatException for malformed or unsupported font data
	 * @throws IllegalArgumentException for invalid arguments or exceeded limits
	 * @see #style()
	 */
	public static StaticFont prepare(byte[] source, FontLimits limits) {
		return new StaticFont(source, limits, true);
	}

	/**
	 * Read one variable font from the current stream position to the end of the stream
	 * with {@link FontLimits#DEFAULT}. The caller retains responsibility for closing
	 * the stream, even if preparation fails.
	 * @param source stream containing a variable WOFF2, TTF or OTF font
	 * @return a reusable, thread-safe exporter independent of the stream
	 * @throws IOException if reading the stream fails
	 * @throws FontFormatException for malformed or unsupported font data
	 * @throws IllegalArgumentException if the source is null or a limit is exceeded
	 * @see #style()
	 */
	public static StaticFont prepare(InputStream source) throws IOException {
		return prepare(source, FontLimits.DEFAULT);
	}

	/**
	 * Read one variable font from the current stream position to the end of the stream.
	 * At most one byte beyond the input limit is read to detect oversized fonts.
	 * The stream stays open on success and failure and can be closed immediately
	 * after preparation.
	 * @param source stream containing a variable WOFF2, TTF or OTF font
	 * @param limits byte limits applied once during preparation
	 * @return a reusable, thread-safe exporter independent of the stream
	 * @throws IOException if reading the stream fails
	 * @throws FontFormatException for malformed or unsupported font data
	 * @throws IllegalArgumentException if the source or limits are null or a limit is exceeded
	 * @see #style()
	 */
	public static StaticFont prepare(InputStream source, FontLimits limits) throws IOException {
		requireArgument(source, SOURCE_ARGUMENT);
		int maxBytes = requireArgument(limits, LIMITS_ARGUMENT).maxInputBytes();
		byte[] data = source.readNBytes(maxBytes);
		if (data.length == maxBytes && source.read() != -1) {
			limits.checkInput((long) maxBytes + 1);
		}
		// The read created a private array, so even uncompressed tables can use it directly.
		return new StaticFont(data, limits, false);
	}

	/**
	 * Read one variable font with {@link FontLimits#DEFAULT}. The file is closed
	 * before this method returns or throws.
	 * @param source path to a variable WOFF2, TTF or OTF font
	 * @return a reusable, thread-safe exporter independent of the file
	 * @throws IOException if the file cannot be accessed, read or closed
	 * @throws FontFormatException for malformed or unsupported font data
	 * @throws IllegalArgumentException if the source is null or a limit is exceeded
	 * @see #style()
	 */
	public static StaticFont prepare(Path source) throws IOException {
		return prepare(source, FontLimits.DEFAULT);
	}

	/**
	 * Read one variable font, checking the file size before opening it and bounding
	 * the read in case the file grows. The file is closed on success and failure.
	 * @param source path to a variable WOFF2, TTF or OTF font
	 * @param limits byte limits applied once during preparation
	 * @return a reusable, thread-safe exporter independent of the file
	 * @throws IOException if the file cannot be accessed, read or closed
	 * @throws FontFormatException for malformed or unsupported font data
	 * @throws IllegalArgumentException if the source or limits are null or a limit is exceeded
	 * @see #style()
	 */
	public static StaticFont prepare(Path source, FontLimits limits) throws IOException {
		requireArgument(source, SOURCE_ARGUMENT);
		requireArgument(limits, LIMITS_ARGUMENT).checkInput(Files.size(source));
		try (InputStream input = Files.newInputStream(source)) {
			return prepare(input, limits);
		}
	}

	/**
	 * Export a single face from source bytes and an existing coordinate map.
	 * For fluent configuration, start with {@link #prepare(byte[])} and call {@link #style()}.
	 * @param source the contents of one variable WOFF2, TTF or OTF font
	 * @param axes design coordinates keyed by four-character tags
	 * @return a new TTF or OTF byte array
	 * @throws FontFormatException for malformed or unsupported font data
	 * @throws IllegalArgumentException for invalid arguments or exceeded limits
	 * @throws IOException if writing the glyph data fails
	 * @see StyleBuilder#build()
	 */
	public static byte[] instantiate(byte[] source, Map<String, ? extends Number> axes) throws IOException {
		return instantiate(source, axes, Advances.STATIC);
	}

	/**
	 * Export a single face from a coordinate map with a specific horizontal advance policy.
	 * @param source the contents of one variable WOFF2, TTF or OTF font
	 * @param axes design coordinates keyed by four-character tags
	 * @param advances the preferred source of horizontal advances
	 * @return a new TTF or OTF byte array
	 * @throws FontFormatException for malformed or unsupported font data
	 * @throws IllegalArgumentException for invalid arguments or exceeded limits
	 * @throws IOException if writing the glyph data fails
	 * @see StyleBuilder#advances(Advances)
	 */
	public static byte[] instantiate(byte[] source, Map<String, ? extends Number> axes, Advances advances)
			throws IOException {
		return instantiate(source, axes, advances, FontLimits.DEFAULT);
	}

	/**
	 * Load a font within the supplied limits and export a single face from a coordinate map.
	 * @param source the contents of one variable WOFF2, TTF or OTF font
	 * @param axes design coordinates keyed by axis tag
	 * @param advances the preferred source of horizontal advances
	 * @param limits byte limits for loading the source
	 * @return a new TTF or OTF byte array
	 * @throws FontFormatException for malformed or unsupported font data
	 * @throws IllegalArgumentException for invalid arguments or exceeded limits
	 * @throws IOException if writing the glyph data fails
	 * @see #prepare(byte[], FontLimits)
	 * @see #style()
	 */
	public static byte[] instantiate(byte[] source, Map<String, ? extends Number> axes, Advances advances,
			FontLimits limits) throws IOException {
		return new StaticFont(source, limits, false).instantiate(axes, advances);
	}

	/**
	 * Return the available axes in font order. Check the supported ranges before
	 * selecting coordinates with {@link #style()}.
	 * @return an unmodifiable map keyed by four-character tags such as {@code wght}
	 * @see AxisTags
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
	 * Start an independent builder with the font's default coordinates and {@link Advances#STATIC}.
	 * Call {@code font.style().build()} to export the default face, or select
	 * supported axes before calling {@link StyleBuilder#build()}.
	 * @return a new mutable style builder
	 * @see #getAxes()
	 */
	public StyleBuilder style() {
		return new StyleBuilder(this);
	}

	/**
	 * Export a face from an existing coordinate map using the default advance widths.
	 * @param axes design coordinates, with defaults for omitted axes
	 * @return a new static font in the format reported by {@link #getOutputFormat()}
	 * @throws FontFormatException for malformed or unsupported font data encountered during export
	 * @throws IllegalArgumentException for invalid arguments or coordinates
	 * @throws IOException if writing the glyph data fails
	 * @see #style()
	 */
	public byte[] instantiate(Map<String, ? extends Number> axes) throws IOException {
		return instantiate(axes, Advances.STATIC);
	}

	/**
	 * Export a face from a coordinate map with a specific horizontal advance policy.
	 * <p>Supply an empty map for the default instance. Every call starts with the original
	 * font defaults.
	 * @param axes design coordinates, with defaults for omitted axes
	 * @param advances the preferred source of horizontal advances
	 * @return a new static font in the format reported by {@link #getOutputFormat()}
	 * @throws FontFormatException for malformed or unsupported font data encountered during export
	 * @throws IllegalArgumentException for invalid arguments or coordinates
	 * @throws IOException if writing the glyph data fails
	 * @see #style()
	 * @see StyleBuilder#advances(Advances)
	 */
	public byte[] instantiate(Map<String, ? extends Number> axes, Advances advances) throws IOException {
		requireArgument(axes, "Axes");
		requireArgument(advances, "Advances");
		// Reading a caller's map and Number values is not part of parsing the font.
		Map<String, Double> values = VariableFace.validatedValues(this.axes, axes);
		try {
			return export(new VariableFace(this.tables, this.axes, values, advances));
		}
		catch (RuntimeException ex) {
			throw FontFormatException.at(FontFormatException.Stage.INSTANTIATION, null, ex);
		}
	}

	/**
	 * Report a missing argument by name so the caller can tell which input to supply.
	 * @param <T> type of the argument
	 * @param value argument to check
	 * @param name label for the error message
	 * @return the same value once known to be non-null
	 */
	static <T> T requireArgument(@Nullable T value, String name) {
		if (value == null) {
			throw new IllegalArgumentException(name + " must not be null");
		}
		return value;
	}

	/**
	 * Turn the selected settings into a standalone font. Resolve layout and color choices, draw
	 * the glyphs and use their final measurements to update the spacing.
	 * @param face source font with one set of axis values
	 * @return complete TTF or OTF file contents
	 * @throws IOException if writing the glyph data fails
	 */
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
			StaticCffUtils.Result cff;
			try {
				cff = StaticCffUtils.freeze(face.tables.need("CFF2"), face.normalized, face.tables.need("head").u16(18),
						widths, ps);
			}
			catch (RuntimeException ex) {
				throw FontFormatException.at(FontFormatException.Stage.INSTANTIATION, "CFF2", ex);
			}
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

	/**
	 * Round a measurement to the nearest whole font unit and check that it fits.
	 * @param x measurement in font units
	 * @return the rounded signed 16-bit value
	 */
	static short signed(double x) {
		return signed(Math.round(x));
	}

	/**
	 * Check that a signed font value fits in two bytes before narrowing it.
	 * @param i whole number to store
	 * @return the same value as a signed short
	 */
	static short signed(long i) {
		if (i < Short.MIN_VALUE || i > Short.MAX_VALUE) {
			throw new IllegalArgumentException("int16 out of range");
		}
		return (short) i;
	}

	/**
	 * Preserve all 16 bits of an unsigned font value when writing through Java's signed short
	 * type. Values above 32767 appear negative in Java.
	 * @param i number from 0 to 65535
	 * @return the two bytes to store
	 */
	static short unsigned(long i) {
		if (i < 0 || i > 65535) {
			throw new IllegalArgumentException("uint16 out of range");
		}
		return (short) i;
	}

	/**
	 * Format an axis value for a font name, using {@code p} for the decimal point so a value
	 * such as 87.5 becomes {@code 87p5}.
	 * @param value axis setting
	 * @return a label without trailing fractional zeros
	 */
	private static String decimal(double value) {
		return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString().replace(".", "p");
	}

	/**
	 * Give the exported font its own names and matching style flags so applications can
	 * distinguish it from other faces in the family.
	 * @param face selected face
	 * @param tables output tables to update
	 * @return the PostScript name used inside the font
	 */
	private static String writeStyle(VariableFace face, Map<String, byte[]> tables) {
		double weight = face.weight();
		boolean italic = face.italic();
		writeStyleFlags(tables, (int) Math.round(weight), italic, face.axisValues().get(AxisTags.WIDTH));
		String family = face.family();
		if (family == null) {
			throw new FontDataException("name", -1, "Missing font family name");
		}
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

	/**
	 * Use familiar names for regular and bold faces and include explicit axis settings to
	 * distinguish other styles.
	 * @param axes requested settings by axis tag
	 * @param weight effective weight
	 * @param italic whether the face is italic
	 * @return style label for the name table
	 */
	private static String styleName(Map<String, Double> axes, double weight, boolean italic) {
		StringBuilder style = new StringBuilder();
		if (weight == FontWeight.REGULAR.getValue()) {
			style.append(italic ? "Italic" : "Regular");
		}
		else if (weight == FontWeight.BOLD.getValue()) {
			style.append(italic ? "Bold Italic" : "Bold");
		}
		else {
			style.append('W').append(decimal(weight));
			if (italic) {
				style.append(" Italic");
			}
		}
		for (Map.Entry<String, Double> entry : axes.entrySet()) {
			if (!entry.getKey().equals(AxisTags.WEIGHT)) {
				style.append(' ').append(entry.getKey()).append(decimal(entry.getValue()));
			}
		}
		return style.toString();
	}

	/**
	 * Keep the style flags consistent across the {@code OS/2} and {@code head} tables.
	 * @param tables output tables to edit
	 * @param weight rounded weight, with 700 and above marked bold
	 * @param italic whether to set the italic flags
	 * @param width width percentage, or null to keep the original width class
	 */
	private static void writeStyleFlags(Map<String, byte[]> tables, int weight, boolean italic, @Nullable Double width) {
		boolean bold = weight >= FontWeight.BOLD.getValue();
		ByteBuffer os = ByteBuffer.wrap(tables.get("OS/2"));
		os.putShort(4, unsigned(weight));
		if (width != null) {
			os.putShort(6, widthClass(width));
		}
		os.putShort(62,
				(short) ((os.getShort(62) & ~0x61) | (bold ? 32 : 0) | (italic ? 1 : 0) | ((bold || italic) ? 0 : 64)));
		ByteBuffer.wrap(tables.get("head")).putShort(44, (short) ((bold ? 1 : 0) | (italic ? 2 : 0)));
	}

	/**
	 * Match a width percentage to the closest standard category, where 100 percent is normal.
	 * @param width width relative to normal, in percent
	 * @return a width class from 1 to 9
	 */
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

	/**
	 * Keep credits, licensing details and labels referenced by other tables when replacing the
	 * family and style names.
	 * @param face source of the original name records
	 * @return preserved text indexed by name identifier
	 */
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

	/**
	 * Encode the selected names as Windows Unicode records followed by their text.
	 * @param names name identifiers and labels in record order
	 * @return the complete OpenType naming table
	 */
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

	/**
	 * Add four-byte words as the font reader will, treating any missing bytes in the last word
	 * as zeros.
	 * @param data table or file contents
	 * @return the low 32 bits of the sum
	 */
	private static int checksum(byte[] data) {
		int total = 0;
		for (int i = 0; i < data.length; i++) {
			total += (data[i] & 255) << (24 - 8 * (i % 4));
		}
		return total;
	}

	/**
	 * Assemble the final font with a directory that tells readers where to find each table. Pad
	 * tables to four-byte boundaries and set the whole-file checksum last.
	 * @param tables finished tables in directory order
	 * @return the complete uncompressed font
	 */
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
	 * Configure and export a static face. Start with {@link StaticFont#style()}.
	 * For a font that supports weight and width, combine both settings to build
	 * a condensed bold face.
	 *
	 * <pre class="code">
	 * byte[] condensedBold = font.style()
	 *     .weight(FontWeight.BOLD)
	 *     .width(75)
	 *     .build();
	 * </pre>
	 *
	 * <p>Each call to {@link #build()} checks the final settings against the
	 * font's {@link StaticFont#getAxes() supported axes}. Settings persist across
	 * builds and the last value for each tag wins. Keep this mutable builder on
	 * one thread.
	 *
	 * @author Gunnar Hillert
	 * @see StaticFont#style()
	 */
	public static final class StyleBuilder {

		/** Prepared font shared by independent builders. */
		private final StaticFont font;

		/** Explicit settings in the order they were supplied. */
		private final Map<String, Double> axes = new LinkedHashMap<>();

		/** Preferred source of horizontal advance widths. */
		private Advances advances = Advances.STATIC;


		private StyleBuilder(StaticFont font) {
			this.font = font;
		}

		/**
		 * Set a named weight such as {@link FontWeight#BOLD}.
		 * @param weight the requested weight
		 * @return this builder
		 * @throws IllegalArgumentException if the weight is null
		 */
		public StyleBuilder weight(FontWeight weight) {
			return weight(requireArgument(weight, "Weight").getValue());
		}

		/**
		 * Set the weight, including fractional coordinates.
		 * @param value the weight coordinate
		 * @return this builder
		 */
		public StyleBuilder weight(double value) {
			return axis(AxisTags.WEIGHT, value);
		}

		/**
		 * Set the width relative to the normal width.
		 * @param percent the width percentage, with 100 for normal
		 * @return this builder
		 */
		public StyleBuilder width(double percent) {
			return axis(AxisTags.WIDTH, percent);
		}

		/**
		 * Set the italic axis. Both choices require a font with an {@code ital} axis.
		 * @param italic true for italic (1), false for upright (0)
		 * @return this builder
		 */
		public StyleBuilder italic(boolean italic) {
			return axis(AxisTags.ITALIC, italic ? 1 : 0);
		}

		/**
		 * Set the slant angle relative to upright.
		 * @param degrees counterclockwise degrees, negative for a rightward slant
		 * @return this builder
		 */
		public StyleBuilder slant(double degrees) {
			return axis(AxisTags.SLANT, degrees);
		}

		/**
		 * Select a design for the intended text size.
		 * @param points the optical size in typographic points
		 * @return this builder
		 */
		public StyleBuilder opticalSize(double points) {
			return axis(AxisTags.OPTICAL_SIZE, points);
		}

		/**
		 * Set a standard or custom axis by its exact tag.
		 * @param tag four-character tag from {@link StaticFont#getAxes()}
		 * @param value coordinate in the font's design units
		 * @return this builder
		 * @throws IllegalArgumentException if the tag is null
		 */
		public StyleBuilder axis(String tag, double value) {
			this.axes.put(requireArgument(tag, "Axis tag"), value);
			return this;
		}

		/**
		 * Choose how to resolve horizontal advance widths.
		 * @param advances the preferred source of horizontal advances
		 * @return this builder
		 * @throws IllegalArgumentException if the policy is null
		 */
		public StyleBuilder advances(Advances advances) {
			this.advances = requireArgument(advances, "Advances");
			return this;
		}

		/**
		 * Export a face using the current settings and the font's defaults for omitted axes.
		 * @return a new TTF or OTF byte array
		 * @throws FontFormatException for malformed or unsupported font data encountered during export
		 * @throws IllegalArgumentException for an unknown axis, nonfinite value or out-of-range coordinate
		 * @throws IOException if writing the glyph data fails
		 * @see StaticFont#getOutputFormat()
		 */
		public byte[] build() throws IOException {
			return this.font.instantiate(this.axes, this.advances);
		}

	}


	/**
	 * Choose how to resolve horizontal advance widths.
	 *
	 * @author Gunnar Hillert
	 * @see StyleBuilder#advances(Advances)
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

		/** File name suffix without the leading dot. */
		private final String fileExtension;

		/**
		 * Associate an outline format with its usual file extension.
		 * @param fileExtension suffix used when saving the font
		 */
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
