import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/**
 * The consoles' pictures from the owner's 4K originals in art/ (part of the repo): the card (Spielen's picture without a
 * staged shot, Start's Spielen card, the source tiles) and the wall (where a console fills the screen or a large stage:
 * the full-screen Start's Spielen slide, Fokus's Spielen hero; owner 2026-12-05: the card stretched over the screen
 * was pixelated):
 *
 *   java tools/consolecards/ConsoleCards.java [art] [app/src/main/assets]
 *
 * art/sources/{ps5,switch,xbox}_4k.png → sources/<id>_card.jpg (640x344, centre crop)
 *                                      → sources/<id>_wall.jpg (1920x1080, the whole frame)
 * New artwork: put it into art/ under these names (a hand-over folder TMP/ is git-ignored) and run this tool.
 * Java's ImageIO cannot read some PNGs (zlib EOF); on macOS the tool then converts them with sips first.
 */
public class ConsoleCards {
    static BufferedImage read(File f) throws Exception {
        BufferedImage im = null;
        try { im = ImageIO.read(f); } catch (Exception e) { /* fall through to sips */ }
        if (im != null) return im;
        File tmp = File.createTempFile("consolecards", ".jpg");
        tmp.deleteOnExit();
        Process p = new ProcessBuilder("sips", "-s", "format", "jpeg", "-s", "formatOptions", "95", f.getPath(), "--out", tmp.getPath())
            .redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        if (p.waitFor() != 0 || (im = ImageIO.read(tmp)) == null) throw new IllegalStateException("cannot read " + f);
        return im;
    }

    /**
     * Centre crop to w : h and scale to w x h: halved by averaging 2 x 2 pixels while at least twice the size (every
     * source pixel counts, no aliasing in the fine wave lines), the rest bicubic.
     */
    static BufferedImage fit(BufferedImage im, int w, int h) {
        double aspect = w / (double) h;
        int cw = im.getWidth(), ch = im.getHeight();
        if (cw / (double) ch > aspect) cw = (int) Math.round(ch * aspect); else ch = (int) Math.round(cw / aspect);
        BufferedImage cur = im.getSubimage((im.getWidth() - cw) / 2, (im.getHeight() - ch) / 2, cw, ch);
        while (cur.getWidth() >= 2 * w && cur.getHeight() >= 2 * h) cur = half(cur);
        if (cur.getWidth() == w && cur.getHeight() == h) return cur;
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(cur, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    /** Half the size, each pixel the mean of its 2 x 2 source pixels (an odd last row or column is dropped). */
    static BufferedImage half(BufferedImage im) {
        int w = im.getWidth() / 2, h = im.getHeight() / 2;
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int[] a = im.getRGB(0, 0, w * 2, h * 2, null, 0, w * 2);
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = 2 * y * 2 * w + 2 * x;
                int p = a[i], q = a[i + 1], r = a[i + 2 * w], s = a[i + 2 * w + 1];
                int red = (((p >> 16) & 255) + ((q >> 16) & 255) + ((r >> 16) & 255) + ((s >> 16) & 255) + 2) >> 2;
                int green = (((p >> 8) & 255) + ((q >> 8) & 255) + ((r >> 8) & 255) + ((s >> 8) & 255) + 2) >> 2;
                int blue = ((p & 255) + (q & 255) + (r & 255) + (s & 255) + 2) >> 2;
                row[x] = (red << 16) | (green << 8) | blue;
            }
            out.setRGB(0, y, w, 1, row, 0, w);
        }
        return out;
    }

    static void jpeg(BufferedImage im, File f, float q) throws Exception {
        f.getParentFile().mkdirs();
        Iterator<ImageWriter> it = ImageIO.getImageWritersByFormatName("jpg");
        ImageWriter w = it.next();
        ImageWriteParam p = w.getDefaultWriteParam();
        p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        p.setCompressionQuality(q);
        try (ImageOutputStream out = ImageIO.createImageOutputStream(f)) {
            w.setOutput(out);
            w.write(null, new IIOImage(im, null, null), p);
        }
        w.dispose();
        System.out.printf("%s %dx%d %d KB%n", f.getPath(), im.getWidth(), im.getHeight(), f.length() / 1024);
    }

    public static void main(String[] args) throws Exception {
        File art = new File(args.length > 0 ? args[0] : "art");
        File out = new File(args.length > 1 ? args[1] : "app/src/main/assets");
        for (String c : new String[]{"ps5", "switch", "xbox"}) {
            BufferedImage im = read(new File(art, "sources/" + c + "_4k.png"));
            jpeg(fit(im, 640, 344), new File(out, "sources/" + c + "_card.jpg"), 0.9f);
            jpeg(fit(im, 1920, 1080), new File(out, "sources/" + c + "_wall.jpg"), 0.88f);
        }
    }
}
