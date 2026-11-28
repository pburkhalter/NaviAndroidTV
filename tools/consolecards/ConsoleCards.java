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
 * The consoles' card pictures (Spielen's picture without a staged shot, Start's Spielen card) from the owner's 4K
 * originals in art/ (part of the repo):
 *
 *   java tools/consolecards/ConsoleCards.java [art] [app/src/main/assets]
 *
 * art/sources/{ps5,switch,xbox}_4k.png → sources/<id>_card.jpg (640x344, centre crop)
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

    /** Centre crop to w : h and scale to w x h. */
    static BufferedImage fit(BufferedImage im, int w, int h) {
        double aspect = w / (double) h;
        int cw = im.getWidth(), ch = im.getHeight();
        if (cw / (double) ch > aspect) cw = (int) Math.round(ch * aspect); else ch = (int) Math.round(cw / aspect);
        BufferedImage sub = im.getSubimage((im.getWidth() - cw) / 2, (im.getHeight() - ch) / 2, cw, ch);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        // Two-step downscale for quality from 4K.
        BufferedImage mid = new BufferedImage(w * 2, h * 2, BufferedImage.TYPE_INT_RGB);
        Graphics2D gm = mid.createGraphics();
        gm.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        gm.drawImage(sub, 0, 0, w * 2, h * 2, null);
        gm.dispose();
        g.drawImage(mid, 0, 0, w, h, null);
        g.dispose();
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
        for (String c : new String[]{"ps5", "switch", "xbox"})
            jpeg(fit(read(new File(art, "sources/" + c + "_4k.png")), 640, 344), new File(out, "sources/" + c + "_card.jpg"), 0.9f);
    }
}
