package com.foodstore.catalog.infra;

import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import org.springframework.stereotype.Component;

/**
 * Validates and re-encodes uploaded product photos.
 * <ul>
 *   <li>Format is detected from the file's magic bytes (JPEG, PNG, WebP) — never from the name or header.</li>
 *   <li>Dimensions are checked before decoding, so "decompression bomb" files are rejected cheaply.</li>
 *   <li>Re-encoding drops all metadata (EXIF GPS etc.) and anything that isn't pixels.</li>
 *   <li>Output: a main image (≤ 1600 px) and a thumbnail (≤ 400 px), JPEG — or PNG when transparent.
 *       Modern formats (WebP/AVIF) are produced per-browser by the storefront's image optimiser.</li>
 * </ul>
 */
@Component
public class ImageProcessor {

    public static final long MAX_BYTES = 5L * 1024 * 1024;
    static final int MAX_SIDE_INPUT = 8000;
    static final long MAX_PIXELS = 40_000_000L;
    static final int MIN_SIDE = 200;
    static final int MAIN_SIDE = 1600;
    static final int THUMB_SIDE = 400;

    public record Processed(byte[] main, byte[] thumb, String extension, String contentType, int width, int height) {
    }

    public Processed process(byte[] input) {
        if (input == null || input.length == 0) {
            throw unsupported("The file is empty");
        }
        if (input.length > MAX_BYTES) {
            throw new ApiException(ErrorCode.FILE_TOO_LARGE, "Images can be at most 5 MB");
        }
        String format = detectFormat(input);
        BufferedImage image = decode(input, format);

        boolean alpha = image.getColorModel().hasAlpha();
        String ext = alpha ? "png" : "jpg";
        BufferedImage main = resize(image, MAIN_SIDE, alpha);
        BufferedImage thumb = resize(image, THUMB_SIDE, alpha);
        return new Processed(encode(main, alpha), encode(thumb, alpha), ext, alpha ? "image/png" : "image/jpeg",
                main.getWidth(), main.getHeight());
    }

    static String detectFormat(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "jpeg";
        }
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return "png";
        }
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "webp";
        }
        throw unsupported("Only JPEG, PNG and WebP images are accepted");
    }

    private static BufferedImage decode(byte[] input, String format) {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format);
        if (!readers.hasNext()) {
            throw unsupported("This image format isn't supported");
        }
        ImageReader reader = readers.next();
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(input))) {
            reader.setInput(in, true, true);
            int w = reader.getWidth(0);
            int h = reader.getHeight(0);
            if (w > MAX_SIDE_INPUT || h > MAX_SIDE_INPUT || (long) w * h > MAX_PIXELS) {
                throw unsupported("Image is too large (max " + MAX_SIDE_INPUT + " px per side)");
            }
            if (Math.min(w, h) < MIN_SIDE) {
                throw unsupported("Image is too small (min " + MIN_SIDE + " px per side)");
            }
            BufferedImage img = reader.read(0);
            if (img == null) {
                throw unsupported("The image could not be read");
            }
            return img;
        } catch (IOException | RuntimeException e) {
            if (e instanceof ApiException api) {
                throw api;
            }
            throw unsupported("The image is damaged or not a valid " + format.toUpperCase());
        } finally {
            reader.dispose();
        }
    }

    private static BufferedImage resize(BufferedImage src, int maxSide, boolean alpha) {
        double scale = Math.min(1.0, (double) maxSide / Math.max(src.getWidth(), src.getHeight()));
        int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
        BufferedImage current = src;
        // halve repeatedly first: plain bicubic in one step looks jagged on big reductions
        while (current.getWidth() / 2 >= w && current.getHeight() / 2 >= h) {
            current = draw(current, current.getWidth() / 2, current.getHeight() / 2, alpha);
        }
        return draw(current, w, h, alpha);
    }

    private static BufferedImage draw(BufferedImage src, int w, int h, boolean alpha) {
        BufferedImage out = new BufferedImage(w, h, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            if (!alpha) {
                g.setColor(java.awt.Color.WHITE);
                g.fillRect(0, 0, w, h);
            }
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.drawImage(src, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static byte[] encode(BufferedImage img, boolean png) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            if (png) {
                ImageIO.write(img, "png", bytes);
                return bytes.toByteArray();
            }
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
                writer.setOutput(out);
                ImageWriteParam param = writer.getDefaultWriteParam();
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(0.85f);
                writer.write(null, new IIOImage(img, null, null), param);
            } finally {
                writer.dispose();
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Image encoding failed", e);
        }
    }

    private static ApiException unsupported(String message) {
        return new ApiException(ErrorCode.UNSUPPORTED_IMAGE, message);
    }
}
