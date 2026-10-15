import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/**
 * Synthetic bank-slip images for the demo. Not a copy of a real bank form.
 * The large watermark is drawn on every file.
 */
final class UsersImages {
    private static final String MARK = "데모 견본 · 실제 효력 없음";

    private UsersImages() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("usage");
            System.exit(1);
        }
        String raw = new String(readAll(System.in), StandardCharsets.UTF_8);
        Path out = Paths.get(args[0]);
        Files.createDirectories(out);
        Font font = loadFont();
        for (Item item : parse(raw)) {
            BufferedImage image = draw(item, font);
            byte[] bytes = "jpeg".equals(item.format) || "pdf".equals(item.format) ? jpeg(image) : png(image);
            Path file = out.resolve(item.file);
            if ("pdf".equals(item.format)) bytes = pdf(bytes, image.getWidth(), image.getHeight());
            Files.write(file, bytes);
            System.out.println("ok " + item.format + " " + image.getWidth() + " " + image.getHeight() + " " + item.file);
        }
    }

    private static BufferedImage draw(Item item, Font font) {
        BufferedImage image = new BufferedImage(item.width, item.height, BufferedImage.TYPE_INT_RGB);
        Graphics2D canvas = image.createGraphics();
        hints(canvas);
        canvas.setColor(new Color(0xD7D1C8));
        canvas.fillRect(0, 0, item.width, item.height);
        int slipW = (int) (item.width * 0.86);
        int slipH = (int) (item.height * 0.86);
        canvas.translate(item.width / 2.0, item.height / 2.0);
        canvas.rotate(Math.toRadians(item.tilt));
        canvas.translate(-slipW / 2.0, -slipH / 2.0);
        drawSlip(canvas, slipW, slipH, font, item);
        canvas.dispose();
        Graphics2D mark = image.createGraphics();
        hints(mark);
        mark.setComposite(AlphaComposite.SrcOver.derive(0.42f));
        mark.setColor(new Color(140, 24, 24));
        int size = Math.max(48, Math.min(item.width, item.height) / 12);
        mark.setFont(font.deriveFont(Font.BOLD, size));
        mark.rotate(Math.toRadians(-18), item.width / 2.0, item.height / 2.0);
        int y = item.height / 2;
        mark.drawString(MARK, 36, y);
        mark.drawString(MARK, 36, y + size + 28);
        mark.dispose();
        return image;
    }

    private static void drawSlip(Graphics2D g, int width, int height, Font font, Item item) {
        g.setColor(new Color(0xF7F1E6));
        g.fillRect(0, 0, width, height);
        g.setColor(new Color(0x1F6F68));
        g.fillRect(0, 0, width, height / 7);
        g.setColor(Color.WHITE);
        g.setFont(font.deriveFont(Font.BOLD, Math.max(28, width / 18f)));
        g.drawString("데모은행", 28, height / 11);
        g.setFont(font.deriveFont(Font.PLAIN, Math.max(18, width / 28f)));
        g.drawString("가상 통장 사본", 28, height / 7 - 16);
        g.setColor(new Color(0x24343A));
        int body = Math.max(22, width / 26);
        g.setFont(font.deriveFont(Font.PLAIN, body));
        int y = height / 5;
        String[] lines = {
            "예금 종류    가상 보통예금",
            "계좌번호    " + item.account,
            "예금주      " + item.holder + " (데모)",
            "개설점      가상지점",
            "잔액        0원 (가상)",
            "이 용지는 시연용 합성본입니다."
        };
        for (String line : lines) {
            y += body + 16;
            g.drawString(line, 36, y);
            g.setStroke(new BasicStroke(1f));
            g.setColor(new Color(0xC9C1B4));
            g.drawLine(36, y + 8, width - 36, y + 8);
            g.setColor(new Color(0x24343A));
        }
        g.setColor(new Color(0x1F6F68));
        g.drawRect(8, 8, width - 16, height - 16);
    }

    private static byte[] png(BufferedImage image) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", out)) throw new IllegalStateException("png");
        return out.toByteArray();
    }

    private static byte[] jpeg(BufferedImage image) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.85f);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    private static byte[] pdf(byte[] jpeg, int width, int height) throws Exception {
        String commands = "q\n" + width + " 0 0 " + height + " 0 0 cm\n/Im0 Do\nQ\n";
        byte[] stream = commands.getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        List<Integer> offsets = new ArrayList<Integer>();
        body.write("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII));
        offsets.add(writeObject(body, 1, "<< /Type /Catalog /Pages 2 0 R >>"));
        offsets.add(writeObject(body, 2, "<< /Type /Pages /Count 1 /Kids [3 0 R] >>"));
        offsets.add(writeObject(body, 3, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + width + " " + height
            + "] /Contents 4 0 R /Resources << /XObject << /Im0 5 0 R >> >> >>"));
        offsets.add(startObject(body, 4));
        writeAscii(body, "<< /Length " + stream.length + " >>\nstream\n");
        body.write(stream);
        writeAscii(body, "endstream\nendobj\n");
        offsets.add(startObject(body, 5));
        writeAscii(body, "<< /Type /XObject /Subtype /Image /Width " + width + " /Height " + height
            + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length " + jpeg.length + " >>\nstream\n");
        body.write(jpeg);
        writeAscii(body, "\nendstream\nendobj\n");
        int xref = body.size();
        writeAscii(body, "xref\n0 6\n0000000000 65535 f \n");
        for (int offset : offsets) writeAscii(body, String.format("%010d 00000 n \n", offset));
        writeAscii(body, "trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF\n");
        return body.toByteArray();
    }

    private static int writeObject(ByteArrayOutputStream body, int id, String dictionary) throws Exception {
        int offset = startObject(body, id);
        writeAscii(body, dictionary + "\nendobj\n");
        return offset;
    }

    private static int startObject(ByteArrayOutputStream body, int id) throws Exception {
        int offset = body.size();
        writeAscii(body, id + " 0 obj\n");
        return offset;
    }

    private static void writeAscii(ByteArrayOutputStream body, String value) throws Exception {
        body.write(value.getBytes(StandardCharsets.US_ASCII));
    }

    private static Font loadFont() throws Exception {
        String[] paths = {
            "/System/Library/Fonts/AppleSDGothicNeo.ttc",
            "/System/Library/Fonts/Supplemental/AppleGothic.ttf"
        };
        for (String path : paths) {
            if (!Files.exists(Paths.get(path))) continue;
            return Font.createFont(Font.TRUETYPE_FONT, Paths.get(path).toFile());
        }
        throw new IllegalStateException("font");
    }

    private static void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    }

    private static List<Item> parse(String raw) {
        List<Item> items = new ArrayList<Item>();
        for (String block : raw.split("\\}\\s*,\\s*\\{")) {
            Item item = new Item();
            item.file = field(block, "file");
            item.format = field(block, "format");
            item.account = field(block, "account");
            item.holder = field(block, "holder");
            item.width = Integer.parseInt(field(block, "width"));
            item.height = Integer.parseInt(field(block, "height"));
            item.tilt = Integer.parseInt(field(block, "tilt"));
            items.add(item);
        }
        if (items.isEmpty()) throw new IllegalArgumentException("items");
        return items;
    }

    private static String field(String block, String name) {
        String key = "\"" + name + "\":";
        int start = block.indexOf(key);
        if (start < 0) throw new IllegalArgumentException(name);
        int value = start + key.length();
        while (value < block.length() && block.charAt(value) == ' ') value++;
        if (block.charAt(value) == '"') {
            int end = block.indexOf('"', value + 1);
            return block.substring(value + 1, end);
        }
        int end = value;
        while (end < block.length() && "-0123456789".indexOf(block.charAt(end)) >= 0) end++;
        return block.substring(value, end);
    }

    private static byte[] readAll(InputStream input) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = input.read(buffer)) >= 0) out.write(buffer, 0, read);
        return out.toByteArray();
    }

    private static final class Item {
        String file, format, account, holder;
        int width, height, tilt;
    }
}
