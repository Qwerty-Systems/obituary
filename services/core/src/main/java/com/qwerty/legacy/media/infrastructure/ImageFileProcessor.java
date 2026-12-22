package com.qwerty.legacy.media.infrastructure;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.media.domain.FileProcessor;
import com.qwerty.legacy.media.domain.PreparedFile;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.stereotype.Component;

/** Checks what a file really is and prepares photos for the web. */
@Component
class ImageFileProcessor implements FileProcessor {
    private static final int MAX_EDGE = 2000;
    private static final long MAX_PIXELS = 50_000_000L;

    /** The client's file name and content type are never trusted. */
    @Override
    public PreparedFile prepare(byte[] d) {
        if (d.length > 12 && (d[0] & 0xff) == 0xff && (d[1] & 0xff) == 0xd8) {
            return photo(d);
        }
        if (d.length > 12 && (d[0] & 0xff) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') {
            return photo(d);
        }
        if (d.length > 12 && d[4] == 'f' && d[5] == 't' && d[6] == 'y' && d[7] == 'p') {
            return new PreparedFile("VIDEO", "video/mp4", "mp4", d);
        }
        if (d.length > 12 && (d[0] & 0xff) == 0x1a && (d[1] & 0xff) == 0x45 && (d[2] & 0xff) == 0xdf) {
            return new PreparedFile("VIDEO", "video/webm", "webm", d);
        }
        throw ApiException.badRequest("Upload a JPEG or PNG photo, or an MP4 or WebM video");
    }

    /** Re-encoding drops EXIF data, including the GPS position, and caps the size. */
    private static PreparedFile photo(byte[] d) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(d))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw ApiException.badRequest("That image cannot be read");
            }
            ImageReader reader = readers.next();
            BufferedImage source;
            try {
                reader.setInput(in);
                if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) {
                    throw ApiException.badRequest("That image is too large. Use one under 50 megapixels.");
                }
                source = reader.read(0);
            } finally {
                reader.dispose();
            }
            double scale = Math.min(1.0, (double) MAX_EDGE / Math.max(source.getWidth(), source.getHeight()));
            int w = Math.max(1, (int) (source.getWidth() * scale));
            int h = Math.max(1, (int) (source.getHeight() * scale));
            int orientation = orientation(d);
            boolean sideways = orientation == 6 || orientation == 8;
            BufferedImage out = new BufferedImage(sideways ? h : w, sideways ? w : h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, out.getWidth(), out.getHeight());
            AffineTransform t = new AffineTransform();
            if (orientation == 3) {
                t.translate(w, h);
                t.rotate(Math.PI);
            } else if (orientation == 6) {
                t.translate(h, 0);
                t.rotate(Math.PI / 2);
            } else if (orientation == 8) {
                t.translate(0, w);
                t.rotate(-Math.PI / 2);
            }
            g.transform(t);
            g.drawImage(source, 0, 0, w, h, null);
            g.dispose();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(out, "jpg", bytes);
            return new PreparedFile("PHOTO", "image/jpeg", "jpg", bytes.toByteArray());
        } catch (IOException e) {
            throw ApiException.badRequest("That image cannot be read");
        }
    }

    private static int orientation(byte[] d) {
        try {
            var dir = ImageMetadataReader.readMetadata(new ByteArrayInputStream(d))
                    .getFirstDirectoryOfType(ExifIFD0Directory.class);
            return dir != null && dir.containsTag(ExifIFD0Directory.TAG_ORIENTATION)
                    ? dir.getInt(ExifIFD0Directory.TAG_ORIENTATION) : 1;
        } catch (Exception e) {
            return 1;
        }
    }
}
