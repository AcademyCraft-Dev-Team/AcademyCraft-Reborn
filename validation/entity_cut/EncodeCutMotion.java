import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.metadata.IIOMetadataNode;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

/** JBR-only preview encoder; original full-resolution smoke screenshots remain untouched. */
public final class EncodeCutMotion {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Usage: EncodeCutMotion <screenshots> <output.gif>");
        var directory = Path.of(args[0]);
        try (var paths = Files.list(directory)) {
            var frames = paths.filter(path -> path.getFileName().toString().matches("entity-cut-motion-\\d{3}\\.png"))
                    .sorted().toList();
            if (frames.size() != 50) throw new IllegalArgumentException("Expected exactly 50 verified motion frames");
            var writer = ImageIO.getImageWritersByFormatName("gif").next();
            try (var output = ImageIO.createImageOutputStream(Path.of(args[1]).toFile())) {
                writer.setOutput(output);
                writer.prepareWriteSequence(null);
                for (int index = 0; index < frames.size(); index++) {
                    var source = ImageIO.read(frames.get(index).toFile());
                    int width = Math.min(960, source.getWidth());
                    var frame = new BufferedImage(width, source.getHeight() * width / source.getWidth(), BufferedImage.TYPE_INT_RGB);
                    var graphics = frame.createGraphics();
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    graphics.drawImage(source, 0, 0, frame.getWidth(), frame.getHeight(), null);
                    graphics.dispose();
                    // Use the actual RGB output image type, independent of the source PNG's color model.
                    var metadata = writer.getDefaultImageMetadata(javax.imageio.ImageTypeSpecifier.createFromRenderedImage(frame), writer.getDefaultWriteParam());
                    var root = (IIOMetadataNode) metadata.getAsTree("javax_imageio_gif_image_1.0");
                    var control = child(root, "GraphicControlExtension");
                    control.setAttribute("disposalMethod", "none");
                    control.setAttribute("userInputFlag", "FALSE");
                    control.setAttribute("transparentColorFlag", "FALSE");
                    control.setAttribute("delayTime", "10");
                    control.setAttribute("transparentColorIndex", "0");
                    if (index == 0) {
                        var extensions = child(root, "ApplicationExtensions");
                        var loop = new IIOMetadataNode("ApplicationExtension");
                        loop.setAttribute("applicationID", "NETSCAPE");
                        loop.setAttribute("authenticationCode", "2.0");
                        loop.setUserObject(new byte[]{1, 0, 0});
                        extensions.appendChild(loop);
                    }
                    metadata.setFromTree("javax_imageio_gif_image_1.0", root);
                    writer.writeToSequence(new IIOImage(frame, null, metadata), writer.getDefaultWriteParam());
                }
                writer.endWriteSequence();
            } finally { writer.dispose(); }
        }
    }

    private static IIOMetadataNode child(IIOMetadataNode parent, String name) {
        for (int i = 0; i < parent.getLength(); i++) {
            if (parent.item(i).getNodeName().equals(name)) return (IIOMetadataNode) parent.item(i);
        }
        var child = new IIOMetadataNode(name);
        parent.appendChild(child);
        return child;
    }
}
