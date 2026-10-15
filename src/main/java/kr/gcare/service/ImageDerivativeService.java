package kr.gcare.service;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.List;
import javax.imageio.*;
import javax.imageio.stream.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Common image upload post-processing: builds a display-size copy and a thumbnail from already validated PNG/JPEG bytes.
 * Pure computation (no storage, no permission logic) so credential and later work-note attachments share one implementation.
 * Re-encoding drops all metadata (EXIF, GPS, ICC text). EXIF orientation is applied to the pixels first.
 * Images are never upscaled. Anything the JDK cannot decode (CMYK JPEG, multi-band, corrupt) fails closed with
 * IMAGE_DERIVATIVE_UNSUPPORTED so callers keep serving only the original.
 * Properties (all optional): gcare.image.display-max-edge (64-8192, default 2048), gcare.image.thumbnail-max-edge (16-1024, default 320),
 * gcare.image.jpeg-quality (0.5-1.0, default 0.85).
 */
@Component
public class ImageDerivativeService {
    public static final String DISPLAY = "DISPLAY", THUMBNAIL = "THUMBNAIL";
    /** Hard decoding cap (width*height) used when the caller does not pass a smaller one. */
    public static final long MAX_PIXELS = 16777216L;

    private final Environment environment;
    public ImageDerivativeService(Environment environment) { this.environment = environment; }

    public static final class Derivative {
        public final String variant, mediaType; public final int width, height; public final byte[] bytes;
        Derivative(String variant, String mediaType, int width, int height, byte[] bytes) { this.variant = variant; this.mediaType = mediaType; this.width = width; this.height = height; this.bytes = bytes; }
    }
    public static final class Failure extends RuntimeException {
        private final String code;
        public Failure(String code) { super(code); this.code = code; }
        public String getCode() { return code; }
    }

    public List<Derivative> derive(byte[] content, String declaredType) { return derive(content, declaredType, MAX_PIXELS); }

    public List<Derivative> derive(byte[] content, String declaredType, long maxPixels) {
        int displayEdge = intSetting("gcare.image.display-max-edge", 2048, 64, 8192), thumbEdge = intSetting("gcare.image.thumbnail-max-edge", 320, 16, 1024);
        float quality = qualitySetting();
        String format = "image/png".equals(declaredType) ? "png" : "image/jpeg".equals(declaredType) ? "jpeg" : null;
        if (format == null || content == null || content.length == 0) throw new Failure("IMAGE_DERIVATIVE_UNSUPPORTED");
        BufferedImage source = decode(content, format, Math.min(maxPixels, MAX_PIXELS));
        BufferedImage display = null, thumbnail = null;
        try {
            boolean alpha = source.getColorModel().hasAlpha();
            int orientation = "jpeg".equals(format) ? exifOrientation(content) : 1;
            display = orient(fit(source, displayEdge, alpha), orientation, alpha);
            thumbnail = fit(display, thumbEdge, alpha);
            List<Derivative> result = new ArrayList<>();
            result.add(encode(DISPLAY, display, alpha, quality));
            result.add(encode(THUMBNAIL, thumbnail, alpha, quality));
            return result;
        } finally {
            source.flush();
            if (display != null) display.flush();
            if (thumbnail != null) thumbnail.flush();
        }
    }

    private int intSetting(String key, int fallback, int min, int max) {
        String configured = environment.getProperty(key);
        if (configured == null || configured.trim().isEmpty()) return fallback;
        try { int value = Integer.parseInt(configured.trim()); if (value < min || value > max) throw new NumberFormatException(); return value; }
        catch (NumberFormatException failure) { throw new Failure("IMAGE_DERIVATIVE_POLICY_INVALID"); }
    }
    private float qualitySetting() {
        String configured = environment.getProperty("gcare.image.jpeg-quality");
        if (configured == null || configured.trim().isEmpty()) return 0.85f;
        try { float value = Float.parseFloat(configured.trim()); if (!(value >= 0.5f && value <= 1.0f)) throw new NumberFormatException(); return value; }
        catch (NumberFormatException failure) { throw new Failure("IMAGE_DERIVATIVE_POLICY_INVALID"); }
    }

    private BufferedImage decode(byte[] content, String format, long maxPixels) {
        ImageReader reader = null;
        try (MemoryCacheImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(content))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new Failure("IMAGE_DERIVATIVE_UNSUPPORTED");
            reader = readers.next();
            if (!format.equalsIgnoreCase(reader.getFormatName())) throw new Failure("IMAGE_DERIVATIVE_UNSUPPORTED");
            reader.setInput(input, true, true);
            int width = reader.getWidth(0), height = reader.getHeight(0);
            if (width < 1 || height < 1) throw new Failure("IMAGE_DERIVATIVE_UNSUPPORTED");
            if ((long) width * height > maxPixels) throw new Failure("IMAGE_DERIVATIVE_TOO_LARGE");
            BufferedImage image = reader.read(0);
            if (image == null) throw new Failure("IMAGE_DERIVATIVE_UNSUPPORTED");
            return image;
        } catch (IOException | RuntimeException failure) {
            if (failure instanceof Failure) throw (Failure) failure;
            throw new Failure("IMAGE_DERIVATIVE_UNSUPPORTED");
        } finally { if (reader != null) reader.dispose(); }
    }

    /** Downscales so the long edge is at most {@code edge}; returns a normalized RGB/ARGB copy even when no scaling is needed. */
    private BufferedImage fit(BufferedImage src, int edge, boolean alpha) {
        int type = alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        int w = src.getWidth(), h = src.getHeight(), longEdge = Math.max(w, h);
        int targetW = w, targetH = h;
        if (longEdge > edge) { double ratio = (double) edge / longEdge; targetW = Math.max(1, (int) Math.round(w * ratio)); targetH = Math.max(1, (int) Math.round(h * ratio)); }
        BufferedImage current = redraw(src, w, h, type, false);
        // Halve repeatedly (bilinear) while far above the target, then one bicubic step: avoids aliasing from a single large reduction.
        while (current.getWidth() / 2 >= targetW && current.getHeight() / 2 >= targetH) {
            BufferedImage next = redraw(current, current.getWidth() / 2, current.getHeight() / 2, type, false);
            current.flush(); current = next;
        }
        if (current.getWidth() != targetW || current.getHeight() != targetH) {
            BufferedImage next = redraw(current, targetW, targetH, type, true);
            current.flush(); current = next;
        }
        return current;
    }
    private BufferedImage redraw(BufferedImage src, int w, int h, int type, boolean bicubic) {
        BufferedImage out = new BufferedImage(w, h, type);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, bicubic ? RenderingHints.VALUE_INTERPOLATION_BICUBIC : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (type == BufferedImage.TYPE_INT_RGB) { g.setColor(Color.WHITE); g.fillRect(0, 0, w, h); }
            g.drawImage(src, 0, 0, w, h, null);
        } finally { g.dispose(); }
        return out;
    }

    private BufferedImage orient(BufferedImage src, int orientation, boolean alpha) {
        if (orientation < 2 || orientation > 8) return src;
        int w = src.getWidth(), h = src.getHeight();
        boolean swap = orientation >= 5;
        BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int dx, dy;
            switch (orientation) {
                case 2: dx = w - 1 - x; dy = y; break;
                case 3: dx = w - 1 - x; dy = h - 1 - y; break;
                case 4: dx = x; dy = h - 1 - y; break;
                case 5: dx = y; dy = x; break;
                case 6: dx = h - 1 - y; dy = x; break;
                case 7: dx = h - 1 - y; dy = w - 1 - x; break;
                default: dx = y; dy = w - 1 - x; break;
            }
            out.setRGB(dx, dy, src.getRGB(x, y));
        }
        src.flush();
        return out;
    }

    private Derivative encode(String variant, BufferedImage image, boolean alpha, float quality) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String writerFormat = alpha ? "png" : "jpeg";
        ImageWriter writer = ImageIO.getImageWritersByFormatName(writerFormat).next();
        try (ImageOutputStream stream = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(stream);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (!alpha) { param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT); param.setCompressionQuality(quality); }
            writer.write(null, new IIOImage(image, null, null), param); // null metadata: nothing from the source is carried over
        } catch (IOException | RuntimeException failure) {
            throw new Failure("IMAGE_DERIVATIVE_UNSUPPORTED");
        } finally { writer.dispose(); }
        return new Derivative(variant, alpha ? "image/png" : "image/jpeg", image.getWidth(), image.getHeight(), out.toByteArray());
    }

    /** Reads the EXIF orientation tag (1-8) from a JPEG APP1 segment; 1 when absent or malformed. */
    static int exifOrientation(byte[] jpeg) {
        int p = 2;
        while (p + 4 <= jpeg.length && (jpeg[p] & 255) == 0xFF) {
            int marker = jpeg[p + 1] & 255;
            if (marker == 0xDA || marker == 0xD9) break;
            int length = ((jpeg[p + 2] & 255) << 8) | (jpeg[p + 3] & 255);
            if (length < 2 || p + 2 + length > jpeg.length) break;
            if (marker == 0xE1 && length >= 16 && jpeg[p + 4] == 'E' && jpeg[p + 5] == 'x' && jpeg[p + 6] == 'i' && jpeg[p + 7] == 'f' && jpeg[p + 8] == 0 && jpeg[p + 9] == 0)
                return tiffOrientation(jpeg, p + 10, p + 2 + length);
            p += 2 + length;
        }
        return 1;
    }
    private static int tiffOrientation(byte[] b, int base, int end) {
        if (end - base < 14) return 1;
        boolean big = b[base] == 'M' && b[base + 1] == 'M';
        if (!big && !(b[base] == 'I' && b[base + 1] == 'I')) return 1;
        long ifd = u32(b, base + 4, big);
        if (ifd < 8 || base + ifd + 2 > end) return 1;
        int p = (int) (base + ifd), count = u16(b, p, big);
        p += 2;
        for (int i = 0; i < count && p + 12 <= end; i++, p += 12) {
            if (u16(b, p, big) == 0x0112 && u16(b, p + 2, big) == 3 && u32(b, p + 4, big) == 1) {
                int value = u16(b, p + 8, big);
                return value >= 1 && value <= 8 ? value : 1;
            }
        }
        return 1;
    }
    private static int u16(byte[] b, int o, boolean big) { return big ? ((b[o] & 255) << 8) | (b[o + 1] & 255) : ((b[o + 1] & 255) << 8) | (b[o] & 255); }
    private static long u32(byte[] b, int o, boolean big) { return big ? ((long) u16(b, o, true) << 16) | u16(b, o + 2, true) : ((long) u16(b, o + 2, false) << 16) | u16(b, o, false); }
}
