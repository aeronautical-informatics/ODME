package odme.odmeeditor;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserManualTest {
    @Test
    void manualImagesExistAndBundledPdfHasValidHeader() throws IOException {
        Path docs = Path.of("src/main/resources/docs");
        String html = Files.readString(docs.resolve("manual-source.html"));
        var images = Pattern.compile("(?i)<img\\b[^>]*\\bsrc\\s*=\\s*[\"']([^\"']+)[\"']").matcher(html);
        assertTrue(images.find(), "No images found in manual-source.html");
        do {
            Path image = docs.resolve(images.group(1)).normalize();
            assertTrue(image.startsWith(docs.resolve("images")) && Files.isRegularFile(image),
                    () -> "Missing or misplaced manual image: " + image);
        } while (images.find());

        try (var pdf = UserManualTest.class.getResourceAsStream("/docs/manual.pdf")) {
            assertNotNull(pdf, "Missing docs/manual.pdf on the classpath");
            assertEquals("%PDF", new String(pdf.readNBytes(4), StandardCharsets.US_ASCII));
        }
    }
}
