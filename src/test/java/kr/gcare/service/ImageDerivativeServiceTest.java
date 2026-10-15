package kr.gcare.service;

import static org.junit.Assert.*;

import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.junit.Test;
import org.springframework.mock.env.MockEnvironment;

public class ImageDerivativeServiceTest {
    private ImageDerivativeService service() { return new ImageDerivativeService(new MockEnvironment()); }
    private static byte[] encode(BufferedImage image, String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, format, out));
        return out.toByteArray();
    }
    private static BufferedImage gradient(int w, int h, int type) {
        BufferedImage image = new BufferedImage(w, h, type);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) image.setRGB(x, y, 0xFF000000 | ((x * 255 / w) << 16) | ((y * 255 / h) << 8) | 0x40);
        return image;
    }
    private static Map<String, ImageDerivativeService.Derivative> byVariant(List<ImageDerivativeService.Derivative> list) {
        Map<String, ImageDerivativeService.Derivative> map = new LinkedHashMap<>();
        for (ImageDerivativeService.Derivative d : list) map.put(d.variant, d);
        return map;
    }
    private static BufferedImage read(byte[] bytes) throws IOException { return ImageIO.read(new ByteArrayInputStream(bytes)); }

    @Test public void downscalesLargeJpegKeepingAspectAndNeverUpscalesSmall() throws Exception {
        Map<String, ImageDerivativeService.Derivative> big = byVariant(service().derive(encode(gradient(4000, 3000, BufferedImage.TYPE_INT_RGB), "jpeg"), "image/jpeg"));
        assertEquals(2048, big.get("DISPLAY").width); assertEquals(1536, big.get("DISPLAY").height);
        assertEquals(320, big.get("THUMBNAIL").width); assertEquals(240, big.get("THUMBNAIL").height);
        assertEquals("image/jpeg", big.get("THUMBNAIL").mediaType);
        BufferedImage decoded = read(big.get("THUMBNAIL").bytes);
        assertEquals(320, decoded.getWidth()); assertEquals(240, decoded.getHeight());
        Map<String, ImageDerivativeService.Derivative> small = byVariant(service().derive(encode(gradient(100, 50, BufferedImage.TYPE_INT_RGB), "png"), "image/png"));
        assertEquals(100, small.get("DISPLAY").width); assertEquals(50, small.get("DISPLAY").height);
        assertEquals(100, small.get("THUMBNAIL").width);
    }
    @Test public void opaquePngBecomesJpegButAlphaPngStaysPng() throws Exception {
        assertEquals("image/jpeg", byVariant(service().derive(encode(gradient(400, 200, BufferedImage.TYPE_INT_RGB), "png"), "image/png")).get("DISPLAY").mediaType);
        BufferedImage alpha = gradient(400, 200, BufferedImage.TYPE_INT_ARGB); alpha.setRGB(0, 0, 0x00000000);
        Map<String, ImageDerivativeService.Derivative> out = byVariant(service().derive(encode(alpha, "png"), "image/png"));
        assertEquals("image/png", out.get("DISPLAY").mediaType); assertEquals("image/png", out.get("THUMBNAIL").mediaType);
        assertEquals(0, read(out.get("DISPLAY").bytes).getRGB(0, 0) >>> 24);
    }
    @Test public void reencodingStripsExifMarker() throws Exception {
        byte[] jpeg = withExif(encode(gradient(64, 32, BufferedImage.TYPE_INT_RGB), "jpeg"), 1, "SECRET-GPS-MARKER");
        assertTrue(new String(jpeg, "ISO-8859-1").contains("SECRET-GPS-MARKER"));
        for (ImageDerivativeService.Derivative d : service().derive(jpeg, "image/jpeg"))
            assertFalse(new String(d.bytes, "ISO-8859-1").contains("SECRET-GPS-MARKER"));
    }
    @Test public void appliesExifOrientationSoSixBecomesPortrait() throws Exception {
        byte[] jpeg = withExif(encode(gradient(200, 100, BufferedImage.TYPE_INT_RGB), "jpeg"), 6, "");
        Map<String, ImageDerivativeService.Derivative> out = byVariant(service().derive(jpeg, "image/jpeg"));
        assertEquals(100, out.get("DISPLAY").width); assertEquals(200, out.get("DISPLAY").height);
        assertEquals(100, read(out.get("DISPLAY").bytes).getWidth());
    }
    @Test public void rejectsPixelBombCorruptAndUnsupportedFormats() throws Exception {
        assertEquals("IMAGE_DERIVATIVE_TOO_LARGE", code(() -> service().derive(encode(gradient(40, 40, BufferedImage.TYPE_INT_RGB), "png"), "image/png", 100)));
        assertEquals("IMAGE_DERIVATIVE_UNSUPPORTED", code(() -> service().derive(new byte[]{1, 2, 3}, "image/png")));
        assertEquals("IMAGE_DERIVATIVE_UNSUPPORTED", code(() -> service().derive(new byte[]{1, 2, 3}, "application/pdf")));
        assertEquals("IMAGE_DERIVATIVE_UNSUPPORTED", code(() -> service().derive(encode(gradient(8, 8, BufferedImage.TYPE_INT_RGB), "png"), "image/jpeg")));
    }
    @Test public void cmykJpegFailsClosedWithClearCode() throws Exception {
        java.awt.image.WritableRaster raster = java.awt.image.Raster.createInterleavedRaster(java.awt.image.DataBuffer.TYPE_BYTE, 8, 8, 4, null);
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writer.setOutput(new MemoryCacheImageOutputStream(out)); writer.write(null, new IIOImage(raster, null, null), null); writer.dispose();
        assertEquals("IMAGE_DERIVATIVE_UNSUPPORTED", code(() -> service().derive(out.toByteArray(), "image/jpeg")));
    }
    @Test public void configurationIsHonouredAndValidated() throws Exception {
        MockEnvironment env = new MockEnvironment().withProperty("gcare.image.display-max-edge", "200").withProperty("gcare.image.thumbnail-max-edge", "50");
        Map<String, ImageDerivativeService.Derivative> out = byVariant(new ImageDerivativeService(env).derive(encode(gradient(400, 200, BufferedImage.TYPE_INT_RGB), "png"), "image/png"));
        assertEquals(200, out.get("DISPLAY").width); assertEquals(50, out.get("THUMBNAIL").width);
        MockEnvironment bad = new MockEnvironment().withProperty("gcare.image.jpeg-quality", "2");
        assertEquals("IMAGE_DERIVATIVE_POLICY_INVALID", code(() -> new ImageDerivativeService(bad).derive(encode(gradient(8, 8, BufferedImage.TYPE_INT_RGB), "png"), "image/png")));
    }

    private interface Call { void run() throws Exception; }
    private static String code(Call call) {
        try { call.run(); } catch (ImageDerivativeService.Failure f) { return f.getCode(); } catch (Exception e) { fail(e.toString()); }
        fail("no failure"); return null;
    }
    /** Inserts a big-endian APP1 Exif segment (orientation plus an ASCII tag carrying the marker) after SOI. */
    private static byte[] withExif(byte[] jpeg, int orientation, String marker) throws IOException {
        ByteArrayOutputStream tiff = new ByteArrayOutputStream();
        byte[] text = (marker + "\0").getBytes("US-ASCII");
        tiff.write(new byte[]{'M', 'M', 0, 42, 0, 0, 0, 8});
        tiff.write(new byte[]{0, 2});
        tiff.write(new byte[]{0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) orientation, 0, 0});
        tiff.write(new byte[]{0x01, 0x0E, 0, 2, 0, 0, 0, (byte) text.length, 0, 0, 0, 38});
        tiff.write(new byte[]{0, 0, 0, 0});
        tiff.write(text);
        byte[] body = tiff.toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg, 0, 2);
        int length = 2 + 6 + body.length;
        out.write(new byte[]{(byte) 0xFF, (byte) 0xE1, (byte) (length >> 8), (byte) length});
        out.write("Exif\0\0".getBytes("US-ASCII")); out.write(body);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }
}
