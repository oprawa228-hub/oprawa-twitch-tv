import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.imageio.ImageIO;

/** Java 17. Run from native with java tools/GenerateTwitchIcons.java. Uses the approved PNGs only. */
class GenerateTwitchIcons {
    static final Path RES = Path.of("app/src/main/res");
    static final String[] DENSITY = {"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};
    static final int[] ICON = {48, 72, 96, 144, 192};
    static BufferedImage read(String name, String expected) throws Exception {
        var path = RES.resolve(name);
        var sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
        if (!sha.equals(expected)) throw new IllegalStateException("Unexpected source " + path);
        return ImageIO.read(path.toFile());
    }

    static void save(BufferedImage src, int w, int h, String name, boolean circular) throws Exception {
        var result = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = result.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (name.startsWith("mipmap-")) {
            // Legacy icons have no system mask. Match the app's 22% tile radius.
            int diameter = circular ? w : Math.round(0.44f * w);
            g.fillRoundRect(0, 0, w, h, diameter, diameter);
            g.setComposite(AlphaComposite.SrcIn);
        }
        g.drawImage(src.getScaledInstance(w, h, Image.SCALE_AREA_AVERAGING), 0, 0, null);
        g.dispose();
        var file = RES.resolve(name);
        Files.createDirectories(file.getParent());
        ImageIO.write(result, "png", file.toFile());
    }

    static int green(int rgb) { return rgb >> 8 & 255; }
    static int clamp(int x) { return Math.min(511, Math.max(0, x)); }
    public static void main(String[] args) throws Exception {
        var square = read("drawable-nodpi/twitch_square.png",
            "de36eaeb6997b460852c7d64845b1234f0eb6a6587456eaba3f7a77af2a31018");
        var wide = read("drawable-xxxhdpi/oprawa_banner.png",
            "3581297beca0f7300a9b3b0922bd260227256ad918b3be8def4706e10aa45396");
        // The visible 72 dp of the 108 dp adaptive layer corresponds to the original square.
        // Keep its pixels in the middle and extend the outer edges into the parallax gutter.
        var background = new BufferedImage(768, 768, BufferedImage.TYPE_INT_RGB);
        var glyph = new BufferedImage(768, 768, BufferedImage.TYPE_INT_ARGB);
        double radius = 0;
        for (int y=0; y<768; y++) for (int x=0; x<768; x++) {
            int sx = clamp(x-128), sy = clamp(y-128);
            int pixel = square.getRGB(sx, sy);
            // Separate neutral white coverage from the saturated purple, including antialiasing.
            // Fill the hidden background by interpolating across each white run between its edges.
            int a = 0, base = pixel;
            if (green(pixel) > 112 || (pixel & 255) - green(pixel) < 144) {
                int l=sx, r=sx;
                while (l>0 && ((square.getRGB(l,sy)&255) - green(square.getRGB(l,sy))) < 144) l--;
                while (r<511 && ((square.getRGB(r,sy)&255) - green(square.getRGB(r,sy))) < 144) r++;
                l = clamp(l-2); r = clamp(r+2);
                base = 0;
                for (int shift : new int[]{16,8,0}) {
                    int first = (square.getRGB(l,sy) >>> shift) & 255;
                    int last = (square.getRGB(r,sy) >>> shift) & 255;
                    base |= ((first*(r-sx)+last*(sx-l))/(r-l)) << shift;
                }
                a = Math.min(255, Math.max(0, Math.round(255f*(green(pixel)-green(base))/(255-green(base)))));
            }
            if (a>127) radius = Math.max(radius,Math.hypot(sx-255.5,sy-255.5)*72/512);
            background.setRGB(x,y,base);
            glyph.setRGB(x,y,a<<24 | 0xffffff);
        }
        if (radius > 33 || radius < 29) throw new IllegalStateException("Check safe area " + radius);
        System.out.printf("White pixels within %.2f dp of adaptive center (safe radius 33 dp)%n", radius);
        for (int i=0; i<ICON.length; i++) {
            String drawable = "drawable-" + DENSITY[i] + "/";
            int layer = ICON[i]*9/4;
            save(background,layer,layer,drawable+"twitch_background.png",false);
            save(glyph,layer,layer,drawable+"twitch_foreground.png",false);
            String dir = "mipmap-" + DENSITY[i] + "/";
            save(square, ICON[i], ICON[i], dir + "ic_launcher.png", false);
            save(square, ICON[i], ICON[i], dir + "ic_launcher_round.png", true);
            if (i<4) save(wide, ICON[i]*10/3, ICON[i]*15/8, drawable+"oprawa_banner.png",false);
        }
    }
}
