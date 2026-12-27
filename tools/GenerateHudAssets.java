import java.awt.BasicStroke;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import javax.imageio.IIOImage;
import javax.imageio.metadata.IIOMetadataNode;

/** Rebuild the HUD bitmaps from the user-supplied font. Run from the repository root. */
public class GenerateHudAssets {
    private static final Color GREEN = new Color(76, 230, 119);

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args.length == 0 ? "." : args[0]);
        Font font = Font.createFont(Font.TRUETYPE_FONT, root.resolve("Font/Devil May Cry.ttf").toFile()).deriveFont(96f);
        Path assets = root.resolve("resource-pack/assets/dmcstyles");
        Files.createDirectories(assets.resolve("textures/font"));
        Files.createDirectories(assets.resolve("font"));
        BufferedImage[] icons = new BufferedImage[7];
        icons[0] = icon(font, "S", new Color(254, 221, 72), -1);
        icons[1] = icon(font, "T", new Color(238, 65, 66), -1);
        write(assets, "swordmaster", "S", icons[0]);
        write(assets, "trickster", "T", icons[1]);
        for (int charge = 0; charge <= 4; charge++) {
            icons[charge + 2] = icon(font, "R", GREEN, charge);
            write(assets, "royalguard_" + charge, "R", icons[charge + 2]);
        }

        BufferedImage flash = prepareBurst(ImageIO.read(root.resolve("Art/style-burst.png").toFile()));
        String[] names = {"swordmaster", "trickster", "royalguard_0", "royalguard_1", "royalguard_2", "royalguard_3", "royalguard_4"};
        BufferedImage[][] impact = new BufferedImage[7][6];
        for (int i = 0; i < icons.length; i++) {
            for (int frame = 1; frame <= 5; frame++) {
                impact[i][frame] = burstFrame(icons[i], flash, frame);
                write(assets, names[i] + "_hit_" + frame, i == 0 ? "S" : i == 1 ? "T" : "R", impact[i][frame]);
            }
        }

        BufferedImage preview = new BufferedImage(1120, 240, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = graphics(preview);
        g.setColor(new Color(17, 20, 25));
        g.fillRect(0, 0, preview.getWidth(), preview.getHeight());
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 15));
        String[] labels = {"Swordmaster", "Trickster", "Royalguard 0%", "25%", "50%", "75%", "100%"};
        for (int i = 0; i < icons.length; i++) {
            g.drawImage(icons[i], 16 + i * 160, 26, null);
            g.setColor(new Color(196, 204, 216));
            int width = g.getFontMetrics().stringWidth(labels[i]);
            g.drawString(labels[i], 80 + i * 160 - width / 2, 198);
        }
        g.dispose();
        Files.createDirectories(root.resolve("docs"));
        ImageIO.write(preview, "png", root.resolve("docs/hud-preview.png").toFile());
        ImageIO.write(icons[6], "png", root.resolve("resource-pack/pack.png").toFile());
        transitionPreview(root.resolve("docs/hud-transition.gif"), icons, impact);
        System.out.println("Generated S, T and five Royalguard charge states using " + font.getFontName());
    }

    private static void transitionPreview(Path output, BufferedImage[] icons, BufferedImage[][] impact) throws Exception {
        var writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (var stream = ImageIO.createImageOutputStream(output.toFile())) {
            writer.setOutput(stream);
            writer.prepareWriteSequence(null);
            int[] order = {0, 1, 6};
            String[] labels = {"SWORDMASTER", "TRICKSTER", "ROYALGUARD"};
            for (int step = 0; step < 60; step++) {
                int from = step / 20;
                int to = (from + 1) % 3;
                int frame = step % 20 - 10;
                BufferedImage image = new BufferedImage(360, 260, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = graphics(image);
                g.setColor(new Color(17, 20, 25));
                g.fillRect(0, 0, 360, 260);
                if (frame < 0) previewLayer(g, icons[order[from]], 1, 1);
                else {
                    if (frame < 6) previewLayer(g, icons[order[from]], 1, 1 - smoothstep(frame / 6.0));
                    BufferedImage incoming = frame >= 1 && frame <= 5 ? impact[order[to]][frame] : icons[order[to]];
                    previewLayer(g, incoming, popScale(frame), 1);
                }
                g.setColor(new Color(196, 204, 216));
                g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 15));
                String caption = frame < 0 ? labels[from] : labels[from] + " → " + labels[to];
                g.drawString(caption, 180 - g.getFontMetrics().stringWidth(caption) / 2, 231);
                g.dispose();
                var metadata = writer.getDefaultImageMetadata(javax.imageio.ImageTypeSpecifier.createFromRenderedImage(image), null);
                String format = metadata.getNativeMetadataFormatName();
                IIOMetadataNode tree = (IIOMetadataNode) metadata.getAsTree(format);
                IIOMetadataNode control = (IIOMetadataNode) tree.getElementsByTagName("GraphicControlExtension").item(0);
                control.setAttribute("delayTime", "5");
                control.setAttribute("disposalMethod", "none");
                if (step == 0) {
                    IIOMetadataNode extensions = new IIOMetadataNode("ApplicationExtensions");
                    IIOMetadataNode loop = new IIOMetadataNode("ApplicationExtension");
                    loop.setAttribute("applicationID", "NETSCAPE");
                    loop.setAttribute("authenticationCode", "2.0");
                    loop.setUserObject(new byte[] {1, 0, 0});
                    extensions.appendChild(loop);
                    tree.appendChild(extensions);
                }
                metadata.setFromTree(format, tree);
                writer.writeToSequence(new IIOImage(image, null, metadata), null);
            }
            writer.endWriteSequence();
        } finally { writer.dispose(); }
    }

    private static void previewLayer(Graphics2D g, BufferedImage image, double scale, double opacity) {
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) opacity));
        double size = 128 * scale;
        AffineTransform transform = AffineTransform.getTranslateInstance(180 - size / 2, 107 - size / 2);
        transform.scale(scale, scale);
        g.drawImage(image, transform, null);
        g.setComposite(AlphaComposite.SrcOver);
    }

    private static double smoothstep(double t) { return t * t * (3 - 2 * t); }

    private static double popScale(int frame) {
        return frame <= 2 ? .65 + .7 * (1 - Math.pow(1 - frame / 2.0, 3))
            : 1.35 - .35 * smoothstep((frame - 2) / 8.0);
    }

    private static BufferedImage prepareBurst(BufferedImage source) {
        if (source == null) throw new IllegalArgumentException("Cannot read Art/style-burst.png");
        int width = source.getWidth(), height = source.getHeight();
        BufferedImage transparent = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        long[][] brightness = new long[height + 1][width + 1];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int pixel = source.getRGB(x, y);
                int value = Math.max(pixel >> 16 & 255, Math.max(pixel >> 8 & 255, pixel & 255));
                int alpha = value * (pixel >>> 24) / 255;
                transparent.setRGB(x, y, (alpha << 24) | 0xFFFFFF);
                brightness[y + 1][x + 1] = alpha + brightness[y][x + 1] + brightness[y + 1][x] - brightness[y][x];
            }
        }
        // Find the dense bright core, not the center of the asymmetric source canvas.
        int radius = Math.max(2, Math.min(width, height) / 20);
        long best = -1;
        double centerX = width / 2.0, centerY = height / 2.0;
        for (int y = radius; y < height - radius; y++) {
            for (int x = radius; x < width - radius; x++) {
                long sum = brightness[y + radius + 1][x + radius + 1] - brightness[y - radius][x + radius + 1]
                    - brightness[y + radius + 1][x - radius] + brightness[y - radius][x - radius];
                if (sum > best) { best = sum; centerX = x; centerY = y; }
            }
        }
        if (best <= 0) throw new IllegalArgumentException("Burst reference has no visible pixels");
        double extentX = 1, extentY = 1;
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            if ((transparent.getRGB(x, y) >>> 24) >= 3) {
                extentX = Math.max(extentX, Math.abs(x - centerX));
                extentY = Math.max(extentY, Math.abs(y - centerY));
            }
        }
        BufferedImage result = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = graphics(result);
        // Fit the rays around the tall HUD letters, rather than inheriting the wide source canvas.
        double scaleX = 48 / extentX, scaleY = 48 / extentY;
        AffineTransform transform = AffineTransform.getTranslateInstance(64 - centerX * scaleX, 64 - centerY * scaleY);
        transform.scale(scaleX, scaleY);
        g.drawImage(transparent, transform, null);
        g.dispose();
        return result;
    }

    private static BufferedImage burstFrame(BufferedImage letter, BufferedImage flash, int frame) {
        double[] scales = {0, .85, 1.15, 1.20, 1.24, 1.26};
        float[] opacity = {0, .45f, 1f, .70f, .38f, .16f};
        BufferedImage image = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = graphics(image);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, opacity[frame]));
        AffineTransform transform = AffineTransform.getTranslateInstance(64 - 64 * scales[frame], 64 - 64 * scales[frame]);
        transform.scale(scales[frame], scales[frame]);
        g.drawImage(flash, transform, null);
        g.setComposite(AlphaComposite.SrcOver);
        g.drawImage(letter, 0, 0, null);
        g.dispose();
        markCorners(image);
        return image;
    }

    private static void write(Path assets, String name, String letter, BufferedImage image) throws Exception {
        ImageIO.write(image, "png", assets.resolve("textures/font/" + name + ".png").toFile());
        String definition = """
            {
              "providers": [
                {"type": "space", "advances": {" ": -65}},
                {"type": "bitmap", "file": "dmcstyles:font/%s.png", "ascent": 8, "height": 64, "chars": ["%s"]}
              ]
            }
            """.formatted(name, letter);
        Files.writeString(assets.resolve("font/" + name + ".json"), definition, StandardCharsets.UTF_8);
    }

    private static BufferedImage icon(Font font, String letter, Color color, int charge) {
        BufferedImage image = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = graphics(image);
        g.scale(2, 2);
        if (charge >= 0) {
            // Four separate clockwise quarters, starting at twelve o'clock.
            for (int segment = 0; segment < 4; segment++) {
                Arc2D arc = new Arc2D.Double(10, 10, 108, 108, 86 - segment * 90, -82, Arc2D.OPEN);
                g.setStroke(new BasicStroke(11f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                g.setColor(new Color(5, 15, 11, 235));
                g.draw(arc);
                g.setStroke(new BasicStroke(6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                g.setPaint(segment < charge
                    ? new GradientPaint(0, 10, new Color(166, 255, 184), 0, 118, GREEN)
                    : new GradientPaint(0, 10, new Color(49, 77, 61), 0, 118, new Color(26, 48, 37)));
                g.draw(arc);
            }
        }
        Shape glyph = capitalGlyph(font, letter, g.getFontRenderContext());
        Rectangle2D bounds = glyph.getBounds2D();
        double height = charge >= 0 ? 57 : 78;
        double scale = Math.min(height / bounds.getHeight(), (charge >= 0 ? 63 : 84) / bounds.getWidth());
        AffineTransform transform = new AffineTransform();
        transform.translate(64 - bounds.getCenterX() * scale, 64 - bounds.getCenterY() * scale);
        transform.scale(scale, scale);
        glyph = transform.createTransformedShape(glyph);
        g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(7, 10, 13, 245));
        g.draw(glyph);
        g.setPaint(new GradientPaint(0, 25, color.brighter(), 0, 101, color.darker()));
        g.fill(glyph);
        g.dispose();

        BufferedImage output = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        Graphics2D downsample = graphics(output);
        downsample.drawImage(image, 0, 0, 128, 128, null);
        downsample.dispose();
        markCorners(output);
        return output;
    }

    private static void markCorners(BufferedImage image) {
        // RG = the actual x/y corner, B=255, alpha=1 (invisible in vanilla text.fsh).
        // This also reserves the full width for BitmapProvider's 65 px advance.
        int right = image.getWidth() - 1, bottom = image.getHeight() - 1;
        image.setRGB(0, 0, 0x010000FF);
        image.setRGB(0, bottom, 0x0100FFFF);
        image.setRGB(right, bottom, 0x01FFFFFF);
        image.setRGB(right, 0, 0x01FF00FF);
    }

    private static Shape capitalGlyph(Font font, String letter, FontRenderContext context) {
        if (font.canDisplay(letter.charAt(0))) return font.createGlyphVector(context, letter).getOutline();
        // The supplied font only contains lowercase letters. Its angular s already has
        // the capital S silhouette; T/R need explicit capital outlines rather than t/r.
        if (letter.equals("S")) {
            if (!font.canDisplay('s')) throw new IllegalArgumentException("Font is missing S/s");
            return font.createGlyphVector(context, "s").getOutline();
        }
        Path2D capital = new Path2D.Double(Path2D.WIND_EVEN_ODD);
        switch (letter) {
            case "T" -> contour(capital,
                0, 9, 22, 9, 32, 0, 38, 9, 100, 9, 84, 26,
                60, 26, 60, 93, 68, 93, 38, 110, 38, 26, 8, 26);
            case "R" -> {
                contour(capital,
                    10, 12, 27, 0, 36, 8, 74, 8, 92, 24, 92, 48,
                    76, 62, 102, 98, 76, 110, 49, 70, 36, 70,
                    36, 96, 10, 110, 10, 28, 0, 22);
                // Closed bowl above a separate diagonal leg makes this unambiguously R.
                contour(capital, 36, 27, 36, 49, 65, 49, 71, 44, 71, 32, 65, 27);
            }
            default -> throw new IllegalArgumentException("No capital outline for " + letter);
        }
        return capital;
    }

    private static void contour(Path2D path, double... coordinates) {
        path.moveTo(coordinates[0], coordinates[1]);
        for (int i = 2; i < coordinates.length; i += 2) path.lineTo(coordinates[i], coordinates[i + 1]);
        path.closePath();
    }

    private static Graphics2D graphics(BufferedImage image) {
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        return g;
    }
}
