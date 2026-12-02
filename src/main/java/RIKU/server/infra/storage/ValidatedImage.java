package RIKU.server.infra.storage;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Set;
import javax.imageio.ImageIO;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

public record ValidatedImage(String format, byte[] bytes) {
    public static ValidatedImage read(MultipartFile file, boolean requireJpeg) throws IOException {
        if (file.isEmpty() || file.getSize() > (requireJpeg ? 2 : 12) * 1024 * 1024) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "이미지 크기를 확인해주세요.");
        }
        try (var source = file.getInputStream(); var input = ImageIO.createImageInputStream(source)) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalid();
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String format = reader.getFormatName().toLowerCase(java.util.Locale.ROOT);
                if (!Set.of("jpeg", "png", "gif", "webp").contains(format) || (requireJpeg && !"jpeg".equals(format))) throw invalid();
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || (long) width * height > 16_000_000 || width > 8192 || height > 8192) throw invalid();
                reader.addIIOReadWarningListener((unused, warning) -> { throw invalid(); });
                BufferedImage pixels = reader.read(0);
                String output = format.equals("jpeg") ? "jpeg" : "png";
                var result = new ByteArrayOutputStream();
                if (!ImageIO.write(pixels, output, result) || result.size() > (requireJpeg ? 2 : 12) * 1024 * 1024) throw invalid();
                return new ValidatedImage(output, result.toByteArray());
            } finally {
                reader.dispose();
            }
        } catch (javax.imageio.IIOException invalidData) {
            throw invalid();
        }
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "올바른 이미지 파일을 선택해주세요.");
    }
}
