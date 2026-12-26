package com.agroshift.backend.lens;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/**
 * Re-draws every photo into a fresh JPEG. Only pixels are copied, so location and other metadata are always
 * removed, and large photos are reduced to a size the model needs.
 */
public final class PhotoSanitizer {
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    static final int MAX_EDGE = 1568;
    static final int MIN_EDGE = 320;
    private static final float QUALITY = 0.85f;

    public static final class RejectedPhoto extends Exception {
        public enum Reason { TOO_LARGE, NOT_AN_IMAGE, TOO_SMALL }

        private final Reason reason;

        RejectedPhoto(Reason reason) {
            super(reason.name());
            this.reason = reason;
        }

        public Reason reason() {
            return reason;
        }
    }

    private PhotoSanitizer() {
    }

    public static byte[] clean(byte[] input) throws RejectedPhoto {
        if (input == null || input.length == 0) {
            throw new RejectedPhoto(RejectedPhoto.Reason.NOT_AN_IMAGE);
        }
        if (input.length > MAX_BYTES) {
            throw new RejectedPhoto(RejectedPhoto.Reason.TOO_LARGE);
        }
        BufferedImage source;
        try {
            source = ImageIO.read(new ByteArrayInputStream(input));
        } catch (IOException | RuntimeException broken) {
            throw new RejectedPhoto(RejectedPhoto.Reason.NOT_AN_IMAGE);
        }
        if (source == null) {
            throw new RejectedPhoto(RejectedPhoto.Reason.NOT_AN_IMAGE);
        }
        int width = source.getWidth();
        int height = source.getHeight();
        if (Math.min(width, height) < MIN_EDGE) {
            throw new RejectedPhoto(RejectedPhoto.Reason.TOO_SMALL);
        }
        double scale = Math.min(1.0, (double) MAX_EDGE / Math.max(width, height));
        int outWidth = Math.max(1, (int) Math.round(width * scale));
        int outHeight = Math.max(1, (int) Math.round(height * scale));
        BufferedImage copy = new BufferedImage(outWidth, outHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = copy.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        graphics.drawImage(source, 0, 0, outWidth, outHeight, null);
        graphics.dispose();
        return jpeg(copy);
    }

    private static byte[] jpeg(BufferedImage image) throws RejectedPhoto {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            throw new IllegalStateException("No JPEG writer");
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(QUALITY);
            writer.write(null, new IIOImage(image, null, null), param);
        } catch (IOException failed) {
            throw new RejectedPhoto(RejectedPhoto.Reason.NOT_AN_IMAGE);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }
}
