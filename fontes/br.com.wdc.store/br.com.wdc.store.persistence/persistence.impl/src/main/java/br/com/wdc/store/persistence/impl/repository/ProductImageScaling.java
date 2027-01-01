package br.com.wdc.store.persistence.impl.repository;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

/**
 * A product's image made smaller, for a page that shows it small: what {@link ProductRepositoryImpl#fetchImage} keeps.
 * Public for a test that stands in for the repository.
 */
public final class ProductImageScaling {

    private ProductImageScaling() {
        // NOOP
    }

    /**
     * The image scaled to {@code size} pixels on its longer side, as PNG. One already within {@code size}, or that is
     * not an image ImageIO reads, is answered as it is.
     */
    public static byte[] scaled(byte[] original, int size) {
        BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(original));
        } catch (IOException e) {
            return original;
        }
        if (image == null) {
            return original;
        }
        int width = image.getWidth();
        int height = image.getHeight();
        double scale = (double) size / Math.max(width, height);
        if (scale >= 1.0) {
            return original;
        }
        int newWidth = Math.max(1, (int) (width * scale));
        int newHeight = Math.max(1, (int) (height * scale));
        var resized = new BufferedImage(newWidth, newHeight, BufferedImage.TYPE_INT_ARGB);
        var g = resized.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(image, 0, 0, newWidth, newHeight, null);
        } finally {
            g.dispose();
        }
        var out = new ByteArrayOutputStream();
        try {
            ImageIO.write(resized, "PNG", out);
        } catch (IOException e) {
            throw new IllegalStateException("Writing a scaled image", e);
        }
        return out.toByteArray();
    }
}
