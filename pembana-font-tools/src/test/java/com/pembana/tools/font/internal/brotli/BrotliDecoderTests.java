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

package com.pembana.tools.font.internal.brotli;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;

import com.pembana.tools.font.FontLimits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verify bounded decoding independently of the WOFF2 container.
 * Compressed examples use Brotli 1.2.1 at quality 11. Header and code length edge cases are hand encoded.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class BrotliDecoderTests {

	/** Hexadecimal sample that needs words from the built-in dictionary to restore its text. */
	private static final String DICTIONARY_STREAM = "1f3400f88d54b5bf1493a3cb34b6b704a61078fa076cd8f1c8ea1308a3965100";


	/** Decode an unaligned slice with unrelated bytes before and after its last word. */
	@Test
	void decompressesSlice() {
		byte[] input = HexFormat.of().parseHex("ff1f7f04f88dd44e777785a895e4e8ec34484858992ac4c00ae119fd50a0235f00ffff");
		byte[] expected = "Little Java tree! ".repeat(64).getBytes(StandardCharsets.US_ASCII);
		assertThat(BrotliDecoder.decompress(input, 1, input.length - 3, expected.length)).isEqualTo(expected);
	}

	/** Decode a dictionary reference using the resource in the decoder package. */
	@Test
	void usesStaticDictionary() {
		byte[] input = HexFormat.of().parseHex(DICTIONARY_STREAM);
		byte[] expected = "brotli compression dictionary example and information".getBytes(StandardCharsets.US_ASCII);
		assertThat(BrotliDecoder.decompress(input, 0, input.length, expected.length)).isEqualTo(expected);
	}

	/** A single literal code consumes no input bits, even for a long run. */
	@Test
	void decodesRepeatedLiteral() {
		byte[] input = HexFormat.of().parseHex("5f9f86815f222c1e0b04b2fc0200");
		byte[] expected = "a".repeat(100_000).getBytes(StandardCharsets.US_ASCII);
		assertThat(BrotliDecoder.decompress(input, 0, input.length, expected.length)).isEqualTo(expected);
	}

	/** Accept an empty stream and short uncompressed blocks that end inside a word. */
	@Test
	void handlesShortStreams() {
		assertThat(BrotliDecoder.decompress(new byte[] { 0x3F }, 0, 1, 0)).isEmpty();
		byte[] input = HexFormat.of().parseHex("8f0080787903");
		assertThat(BrotliDecoder.decompress(input, 0, input.length, 2)).isEqualTo(new byte[] { 'x', 'y' });
	}

	/** Bytes beyond a complete stream are legal only outside the declared input slice. */
	@Test
	void requiresExactStreamLength() {
		byte[] input = { 0x06, (byte) 0xFF };
		assertThat(BrotliDecoder.decompress(input, 0, 1, 0)).isEmpty();
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 0, 2, 0));
		input[1] = 0;
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 0, 2, 0));
	}

	/** A one-byte uncompressed block must use the minimum four nibbles for MLEN minus one. */
	@Test
	void rejectsOverlongBlockLengths() {
		byte[] minimal = HexFormat.of().parseHex("0000106103");
		assertThat(BrotliDecoder.decompress(minimal, 0, minimal.length, 1)).isEqualTo(new byte[] { 'a' });
		for (String hex : new String[] { "040000016103", "08000000106103" }) {
			byte[] input = HexFormat.of().parseHex(hex);
			assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 0, input.length, 1));
		}
	}

	/** One metadata byte requires one length byte, even though MSKIPLEN minus one is zero. */
	@Test
	void rejectsOverlongMetadataLengths() {
		byte[] minimal = HexFormat.of().parseHex("2c006103");
		assertThat(BrotliDecoder.decompress(minimal, 0, minimal.length, 0)).isEmpty();
		for (String hex : new String[] { "4c00006103", "6c0000006103" }) {
			byte[] input = HexFormat.of().parseHex(hex);
			assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 0, input.length, 0));
		}
	}

	/** Accept the smallest lengths that require a fifth nibble or second metadata length byte. */
	@Test
	void acceptsLongerCanonicalLengths() {
		byte[] block = new byte[4 + 65537 + 1];
		block[0] = 0x04;
		block[2] = 0x10;
		block[3] = 0x01;
		block[block.length - 1] = 0x03;
		assertThat(BrotliDecoder.decompress(block, 0, block.length, 65537)).hasSize(65537);
		byte[] metadata = new byte[3 + 257 + 1];
		metadata[0] = 0x4C;
		metadata[1] = (byte) 0x80;
		metadata[metadata.length - 1] = 0x03;
		assertThat(BrotliDecoder.decompress(metadata, 0, metadata.length, 0)).isEmpty();
	}

	/** The low three bits of 0x06 end an empty stream. RFC 7932 requires all five unused bits to be zero. */
	@Test
	void rejectsNonzeroPaddingAfterEmptyStream() {
		byte[] input = { (byte) 0xFF, 0x06, (byte) 0xFF };
		assertThat(BrotliDecoder.decompress(input, 1, 1, 0)).isEmpty();
		for (int bit = 3; bit < 8; bit++) {
			input[1] = (byte) (0x06 | (1 << bit));
			assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 1, 1, 0));
		}
	}

	/** A final compressed block in this stream ends one bit into the last byte. */
	@Test
	void rejectsNonzeroPaddingAfterCompressedBlock() {
		byte[] input = HexFormat.of().parseHex(DICTIONARY_STREAM);
		for (int bit = 1; bit < 8; bit++) {
			input[input.length - 1] = (byte) (1 << bit);
			assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 0, input.length, 53));
		}
	}

	/** An empty last block following the two uncompressed bytes 'x' and 'y' leaves six padding bits. */
	@Test
	void rejectsNonzeroPaddingAfterEndMarker() {
		byte[] input = HexFormat.of().parseHex("8f0080787983");
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 0, input.length, 2));
	}

	/** Decode the long window prefix for 17 and 10 through 15 window bits. */
	@Test
	void acceptsExtendedWindowSizes() {
		for (int suffix : new int[] { 0, 2, 3, 4, 5, 6, 7 }) {
			byte[] empty = { (byte) (0x81 | (suffix << 4)), 1 };
			assertThat(BrotliDecoder.decompress(empty, 0, empty.length, 0)).isEmpty();
		}
	}

	/** The window suffix 001 and the reserved metadata bit must both be rejected. */
	@Test
	void rejectsReservedHeaders() {
		byte[] window = { (byte) 0x91, 1 };
		byte[] metadata = { 0x1C };
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(window, 0, window.length, 0));
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(metadata, 0, metadata.length, 0));
	}

	/** Consecutive code 17 runs grow to 587 zero lengths in a 256-symbol literal alphabet. */
	@Test
	void rejectsRepeatPastAlphabet() {
		byte[] stream = HexFormat.of().parseHex("020000000000070000000000");
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(stream, 0, stream.length, 1));
	}

	/** Reject a missing end marker even when the next byte in the array would complete it. */
	@Test
	void rejectsTruncatedSlice() {
		byte[] input = HexFormat.of().parseHex("8f0080787903");
		for (int length = 0; length < input.length; length++) {
			int truncated = length;
			assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 0, truncated, 2));
		}
	}

	/** The expected size is exact, including when the decoded stream is too short. */
	@Test
	void rejectsIncorrectOutputSize() {
		byte[] input = HexFormat.of().parseHex("8f0080787903");
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 0, input.length, 1));
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 0, input.length, 3));
	}

	/** Bound the input slice and decoded bytes independently of the surrounding array. */
	@Test
	void checksLimitsBeforeAllocatingOutput() {
		byte[] input = HexFormat.of().parseHex("ff8f0080787903ff");
		for (int extra : new int[] { 0, 1 }) {
			FontLimits limits = new FontLimits(6 + extra, 2 + extra);
			assertThat(BrotliDecoder.decompress(input, 1, 6, 2, limits)).containsExactly('x', 'y');
		}
		assertThatIllegalArgumentException()
			.isThrownBy(() -> BrotliDecoder.decompress(input, 1, 6, 2, new FontLimits(5, 2)));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> BrotliDecoder.decompress(input, 1, 6, 2, new FontLimits(6, 1)));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> BrotliDecoder.decompress(input, 1, 6, Integer.MAX_VALUE))
			.withMessageContaining("exceeds");
		FontLimits largest = new FontLimits(6, Integer.MAX_VALUE);
		assertThatIllegalArgumentException()
			.isThrownBy(() -> BrotliDecoder.decompress(input, 1, 6, Integer.MAX_VALUE, largest))
			.withMessageContaining("array size");
	}

	/** A small declared size cannot authorize a larger block during decoding. */
	@Test
	void enforcesLimitDuringDecompression() {
		byte[] input = HexFormat.of().parseHex("5f9f86815f222c1e0b04b2fc0200");
		FontLimits limits = new FontLimits(input.length, 16);
		assertThatIllegalArgumentException()
			.isThrownBy(() -> BrotliDecoder.decompress(input, 0, input.length, 16, limits))
			.withMessageContaining("broken");
	}

	/** Skip three metadata bytes before an uncompressed block, respecting the supplied slice. */
	@Test
	void skipsMetadataWithinSlice() {
		byte[] input = HexFormat.of().parseHex("ff2c01616263080008787903ff");
		assertThat(BrotliDecoder.decompress(input, 1, input.length - 2, 2)).isEqualTo(new byte[] { 'x', 'y' });
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 1, 4, 2));
	}

	/** Reuse bytes produced by the same copy, including the last partial repetition. */
	@Test
	void expandsOverlappingCopies() {
		byte[] input = HexFormat.of().parseHex("1f5702f8056ec0c6daa8283016d000a056db01");
		byte[] expected = "aaabbbcccdde".repeat(50).getBytes(StandardCharsets.US_ASCII);
		assertThat(BrotliDecoder.decompress(input, 0, input.length, expected.length)).isEqualTo(expected);
	}

	/** Shorten the meta-block by one byte while leaving room in the output array. */
	@Test
	void rejectsCopyBeyondBlockEnd() {
		byte[] input = HexFormat.of().parseHex("1f5602f8056ec0c6daa8283016d000a056db01");
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 0, input.length, 600));
	}

	/** A transformed word must also fit inside the declared meta-block, even with spare output space. */
	@Test
	void rejectsDictionaryWordBeyondBlockEnd() {
		byte[] input = HexFormat.of().parseHex(DICTIONARY_STREAM);
		input[1]--;
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 0, input.length, 53));
	}

	/** Validate the slice before adding its length to the offset or allocating the output. */
	@Test
	void rejectsInvalidRanges() {
		byte[] input = { 0x3F };
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, -1, 1, 0));
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 0, -1, 0));
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 1, Integer.MAX_VALUE, 0));
		assertThatIllegalArgumentException().isThrownBy(() -> BrotliDecoder.decompress(input, 0, 1, -1));
	}

}
