package com.sonrisa.storage.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class FileValidationTest {

	private static byte[] bytes(int... values) {
		byte[] out = new byte[values.length];
		for (int i = 0; i < values.length; i++) {
			out[i] = (byte) values[i];
		}
		return out;
	}

	@Test
	void recognisesPdfPngAndJpegByTheirRealSignature() {
		assertThat(AllowedType.detect("%PDF-1.7\nsynthetic".getBytes(StandardCharsets.US_ASCII)))
				.contains(AllowedType.PDF);
		assertThat(AllowedType.detect(bytes(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0))).contains(AllowedType.PNG);
		assertThat(AllowedType.detect(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 0x10))).contains(AllowedType.JPEG);
	}

	@Test
	void rejectsExecutablesTextArchivesAndTruncatedSignatures() {
		assertThat(AllowedType.detect(bytes('M', 'Z', 0x90, 0, 3, 0, 0, 0))).isEmpty();
		assertThat(AllowedType.detect(bytes(0x7F, 'E', 'L', 'F', 2, 1, 1, 0))).isEmpty();
		assertThat(AllowedType.detect("plain text, not a pdf".getBytes(StandardCharsets.US_ASCII))).isEmpty();
		assertThat(AllowedType.detect(bytes('P', 'K', 3, 4, 0, 0, 0, 0))).isEmpty();
		assertThat(AllowedType.detect(bytes('%', 'P', 'D'))).isEmpty();
		assertThat(AllowedType.detect(bytes(0x89, 'P', 'N', 'G'))).isEmpty();
		assertThat(AllowedType.detect(new byte[0])).isEmpty();
	}

	@Test
	void sanitizedNamesHaveNoPathsOrControlCharacters() {
		assertThat(FileNames.sanitize("../../etc/passwd.pdf")).isEqualTo("passwd.pdf");
		assertThat(FileNames.sanitize("C:\\Users\\x\\scan.PNG")).isEqualTo("scan.PNG");
		assertThat(FileNames.sanitize("a\u0000b\u0007c\r\nd<e>.pdf")).isEqualTo("abcde.pdf");
		assertThat(FileNames.sanitize("report\u202Egpj.exe")).doesNotContain("\u202E");
		assertThat(FileNames.sanitize("  ..  ")).isEqualTo(FileNames.FALLBACK);
		assertThat(FileNames.sanitize(null)).isEqualTo(FileNames.FALLBACK);
		assertThat(FileNames.sanitize("a   b.pdf")).isEqualTo("a b.pdf");
	}

	@Test
	void longNamesAreCutButKeepTheirExtension() {
		String sanitized = FileNames.sanitize("x".repeat(500) + ".pdf");

		assertThat(sanitized).hasSize(FileNames.MAX_LENGTH).endsWith(".pdf");
		assertThat(FileNames.sanitize("y".repeat(500))).hasSize(FileNames.MAX_LENGTH);
	}
}
