package id.hudforge.pack;

import id.hudforge.model.ElementDef;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** Free-form texture library: any .png under the textures folder, in any sub-folder layout. */
public final class TextureStore {

    public record Info(String name, int width, int height, long size) {}

    private final Path root;

    public TextureStore(Path root) throws IOException {
        this.root = root.toAbsolutePath().normalize();
        Files.createDirectories(this.root);
    }

    public Path root() {
        return root;
    }

    public static boolean validName(String n) {
        return n != null
                && ElementDef.TEXTURE.matcher(n).matches()
                && !n.contains("..")
                && !n.startsWith("/")
                && !n.contains("//");
    }

    public Path resolve(String name) throws IOException {
        if (!validName(name)) throw new IOException("Invalid texture name: " + name);
        Path p = root.resolve(name).normalize();
        if (!p.startsWith(root)) throw new IOException("Invalid texture name: " + name);
        return p;
    }

    /** @return the image as ARGB, or null if the file does not exist or is not readable */
    public BufferedImage read(String name) {
        try {
            Path p = resolve(name);
            if (!Files.isRegularFile(p)) return null;
            BufferedImage src = ImageIO.read(p.toFile());
            if (src == null) return null;
            BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
            out.getGraphics().drawImage(src, 0, 0, null);
            return out;
        } catch (IOException e) {
            return null;
        }
    }

    public byte[] readBytes(String name) throws IOException {
        Path p = resolve(name);
        if (!Files.isRegularFile(p)) return null;
        return Files.readAllBytes(p);
    }

    public void write(String name, byte[] png) throws IOException {
        Path p = resolve(name);
        Files.createDirectories(p.getParent());
        Files.write(p, png);
    }

    public boolean delete(String name) throws IOException {
        Path p = resolve(name);
        return Files.deleteIfExists(p);
    }

    public List<Info> list() throws IOException {
        List<Info> out = new ArrayList<>();
        try (Stream<Path> s = Files.walk(root)) {
            s.filter(Files::isRegularFile)
                    .filter(f -> f.getFileName().toString().toLowerCase().endsWith(".png"))
                    .sorted(Comparator.comparing(Path::toString))
                    .forEach(f -> {
                        String rel = root.relativize(f).toString().replace('\\', '/');
                        if (!validName(rel)) return;
                        int w = 0;
                        int h = 0;
                        try {
                            BufferedImage img = ImageIO.read(f.toFile());
                            if (img != null) {
                                w = img.getWidth();
                                h = img.getHeight();
                            }
                        } catch (IOException ignored) {
                            // listed with 0x0
                        }
                        long size = 0;
                        try {
                            size = Files.size(f);
                        } catch (IOException ignored) {
                            // keep 0
                        }
                        out.add(new Info(rel, w, h, size));
                    });
        }
        return out;
    }
}
