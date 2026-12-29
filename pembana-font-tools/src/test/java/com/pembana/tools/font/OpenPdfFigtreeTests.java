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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openpdf.text.Document;
import org.openpdf.text.Font;
import org.openpdf.text.Paragraph;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PRIndirectReference;
import org.openpdf.text.pdf.PRStream;
import org.openpdf.text.pdf.PdfDictionary;
import org.openpdf.text.pdf.PdfName;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.PdfWriter;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verify the generated Figtree faces in PDFs written and read by OpenPDF.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class OpenPdfFigtreeTests {

	/** Directory containing the upright and italic variable Figtree fonts. */
	private static final Path FIXTURES = Path.of("src/test/resources/fixtures/figtree");

	/** Sample text with accented letters for checking Unicode extraction after embedding. */
	private static final String TEXT = "Pembana · Ú Ā É ç Ö è";


	/**
	 * Check the PDF widths against the original Pembana report fonts in 1000 units
	 * per em. The upright Ú intentionally has the same width at both weights.
	 */
	@ParameterizedTest(name = "{0}")
	@CsvSource(textBlock = """
			# Face,              Source,                         wght,   a,   Ú,   Ā
			Figtree-Regular,     Figtree-Variable.woff2,          400, 510, 709, 677
			Figtree-Bold,        Figtree-Variable.woff2,          700, 533, 709, 714
			Figtree-Italic,      Figtree-Italic-Variable.woff2,   400, 587, 707, 682
			Figtree-BoldItalic,  Figtree-Italic-Variable.woff2,   700, 597, 704, 717
			""")
	void embedsFaceWithUnicodeTextAndWidths(String face, String source, int weight, int aWidth, int uAcuteWidth,
			int aMacronWidth) throws IOException {

		byte[] woff2 = Files.readAllBytes(FIXTURES.resolve(source));
		byte[] ttf = StaticFont.instantiate(woff2, Map.of("wght", weight));
		try (PdfReader reader = new PdfReader(createPdf(face, ttf))) {
			assertThat(new PdfTextExtractor(reader).getTextFromPage(1)).isEqualTo(TEXT);
			BaseFont font = readEmbeddedFont(reader);
			assertThat(font.getPostscriptFontName()).endsWith(face);
			assertThat(font.getWidth('a')).as("width of a").isEqualTo(aWidth);
			assertThat(font.getWidth('Ú')).as("width of Ú").isEqualTo(uAcuteWidth);
			assertThat(font.getWidth('Ā')).as("width of Ā").isEqualTo(aMacronWidth);
		}
	}

	/**
	 * Embed a converted font in a one-page PDF for text and spacing checks.
	 * @param face name of the converted face
	 * @param ttf exported TrueType font
	 * @return the PDF held in memory
	 * @throws IOException if the font cannot be loaded or the PDF cannot be written
	 */
	private static byte[] createPdf(String face, byte[] ttf) throws IOException {
		BaseFont font = BaseFont.createFont(face + ".ttf", BaseFont.IDENTITY_H, BaseFont.EMBEDDED, BaseFont.NOT_CACHED,
				ttf, null);
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try (Document document = new Document()) {
			PdfWriter.getInstance(document, output);
			document.open();
			document.add(new Paragraph(TEXT, new Font(font, 12)));
		}
		return output.toByteArray();
	}

	/**
	 * Check that the page has one font with embedded TrueType bytes and open it for name and
	 * width checks.
	 * @param reader reader for the generated PDF
	 * @return the font referenced by the first page
	 * @throws IOException if the embedded font data cannot be read
	 */
	private static BaseFont readEmbeddedFont(PdfReader reader) throws IOException {
		PdfDictionary fonts = reader.getPageN(1).getAsDict(PdfName.RESOURCES).getAsDict(PdfName.FONT);
		assertThat(fonts.getKeys()).hasSize(1);
		PdfName key = fonts.getKeys().iterator().next();
		PdfDictionary font = fonts.getAsDict(key);
		assertThat(font.getAsName(PdfName.SUBTYPE)).isEqualTo(PdfName.TYPE0);
		PdfDictionary descendant = font.getAsArray(PdfName.DESCENDANTFONTS).getAsDict(0);
		PdfDictionary descriptor = descendant.getAsDict(PdfName.FONTDESCRIPTOR);
		PRStream stream = (PRStream) descriptor.getAsStream(PdfName.FONTFILE2);
		assertThat(stream).as("embedded TrueType font").isNotNull();
		assertThat(PdfReader.getStreamBytes(stream)).as("TrueType header").startsWith(0, 1, 0, 0);
		return BaseFont.createFont((PRIndirectReference) fonts.get(key));
	}

}
