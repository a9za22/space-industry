// Run from project root: java tools/MachineArt.java   (JDK 21+, no dependencies)
// Original 32px pixel art. Generates ONLY the retained biomass_briquette item
// texture and its item model; the four retired v0.4 machine visuals have been removed.
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import javax.imageio.ImageIO;

class MachineArt {
    static final Path ASSETS = Path.of("spaceindustry-neoforge/src/main/resources/assets/spaceindustry");
    static final Random noise = new Random();
    static BufferedImage tile;

    static int tone(int c, double scale) {
        int rgb = 0;
        for (int i = 0; i < 24; i += 8) {
            rgb |= Math.min(255, (int) (((c >> i) & 255) * scale)) << i;
        }
        return rgb;
    }

    static void pixel(int x, int y, int c) {
        tile.setRGB(x, y, 0xff000000 | c);
    }

    static void save(String name) throws Exception {
        for (int x = 0; x < 32; x++) {
            for (int y = 0; y < 32; y++) {
                if (tile.getRGB(x, y) != 0) {
                    pixel(x, y, tone(tile.getRGB(x, y), .92 + .16 * noise.nextDouble()));
                }
            }
        }
        Path p = ASSETS.resolve("textures/" + name + ".png");
        Files.createDirectories(p.getParent());
        ImageIO.write(tile, "png", p.toFile());
    }

    static void briquette() throws Exception {
        noise.setSeed(1942);
        tile = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        for (int x = 2; x < 30; x++) {
            int back = 4 + Math.abs(x - 19) / 2;
            int front = 26 - Math.abs(x - 12) / 2;
            int ridge = Math.min(front, 16 - Math.abs(x - 12) / 2);
            for (int y = back; y <= front; y++) {
                int c = y < ridge ? 0xe5b863 : x <= 12 ? 0xab6b39 : 0x714127;
                if (y == ridge || x == 12 && y > ridge) c = 0xf5cc73;
                if (noise.nextInt(5) == 0) c = tone(c, noise.nextBoolean() ? .68 : 1.27);
                int t = x <= 12 && y >= ridge ? -20 : (y < ridge ? 2 * (y - 10) + x - 12 : 2 * (ridge - 10) + x - 12);
                if (t >= 3 && t <= 8) c = y < ridge ? 0x74934f : 0x466144;
                if (x == 2 || x == 29 || y == front || y == back) c = 0x2e2324;
                pixel(x, y, c);
            }
        }
        save("item/biomass_briquette");
    }

    public static void main(String[] args) throws Exception {
        briquette();
        Files.writeString(ASSETS.resolve("models/item/biomass_briquette.json"), """
                {
                  "parent": "minecraft:item/generated",
                  "textures": {"layer0": "spaceindustry:item/biomass_briquette"}
                }
                """);
    }
}
