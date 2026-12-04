package com.garbigo.auth.service;

import com.garbigo.auth.exception.CustomException;
import com.garbigo.auth.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.regex.Pattern;

/**
 * Profile pictures live on the storage the administrator configured for the auth service (STORAGE_MODE, STORAGE_ROOT or
 * the NAS mount), next to the collector application documents, and are served back by this service.
 *
 * Every upload is decoded, shrunk to a sensible size and saved again as a plain JPEG. That removes location and camera
 * details hidden in the photo (EXIF), makes sure the file really is a picture, and keeps downloads small. The file name is
 * a random token, so a new picture gets a new address and old addresses stop working.
 */
@Service
public class ProfilePictureService {

    private static final Logger log = LoggerFactory.getLogger(ProfilePictureService.class);
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9]{1,64}");
    private static final Pattern PICTURE_NAME = Pattern.compile("(cover-)?[a-f0-9]{32}\\.jpg");
    private static final long MAX_PIXELS = 50_000_000L;

    private final DiskStorageService storage;
    private final SecureRandom random = new SecureRandom();

    @Value("${app.profile-picture.folder:profile-pictures}")
    private String folder;

    @Value("${app.profile-picture.max-mb:8}")
    private int maxMb;

    @Value("${app.profile-picture.max-edge-px:1024}")
    private int maxEdge;

    @Value("${app.profile-picture.public-base-url:}")
    private String publicBaseUrl;

    public ProfilePictureService(DiskStorageService storage) {
        this.storage = storage;
    }

    /** True when the configured storage can hold pictures. When false the caller can fall back to another place. */
    public boolean available() {
        return storage.isConfigured();
    }

    /**
     * Saves the picture for this user, removes the one it replaces, and returns the address to store on the profile.
     * The user is updated in memory (key and address); the caller saves it.
     */
    public String store(User user, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new CustomException("Please choose a picture to upload.");
        }
        if (!SAFE_ID.matcher(user.getId()).matches()) {
            throw new CustomException("We couldn't save your profile picture. Please try again.");
        }
        long limit = Math.max(1, maxMb) * 1024L * 1024L;
        if (file.getSize() > limit) {
            throw new CustomException("That picture is too large. Please choose one smaller than " + Math.max(1, maxMb) + " MB.");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new CustomException("We couldn't read that picture. Please try again.");
        }
        byte[] jpeg = normalise(bytes);

        String name = HexFormat.of().formatHex(randomBytes()) + ".jpg";
        String target = folder + "/" + user.getId();
        DiskStorageService.StoredFile stored = storage.upload(target, name, jpeg);

        String previous = user.getProfilePictureKey();
        user.setProfilePictureKey(stored.path());
        String url = baseUrl() + "/media/profile/" + user.getId() + "/" + name;
        user.setProfilePictureUrl(url);
        if (previous != null && !previous.equals(stored.path())) {
            storage.deleteQuietly(previous);
        }
        log.info("PROFILE PICTURE: saved for user {} ({} KB)", user.getId(), Math.max(1, jpeg.length / 1024));
        return url;
    }

    /**
     * Saves a cover photo, the wide picture across the top of a profile. It goes through the same checks as a profile
     * picture, but may be larger. The previous cover is removed. The user is updated in memory; the caller saves it.
     */
    public String storeCover(User user, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new CustomException("Please choose a picture for your cover.");
        }
        if (!SAFE_ID.matcher(user.getId()).matches()) {
            throw new CustomException("We couldn't save your cover photo. Please try again.");
        }
        long limit = Math.max(1, maxMb) * 1024L * 1024L;
        if (file.getSize() > limit) {
            throw new CustomException("That picture is too large. Please choose one smaller than " + Math.max(1, maxMb) + " MB.");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new CustomException("We couldn't read that picture. Please try again.");
        }
        byte[] jpeg = normalise(bytes, 1800);

        String name = "cover-" + HexFormat.of().formatHex(randomBytes()) + ".jpg";
        DiskStorageService.StoredFile stored = storage.upload(folder + "/" + user.getId(), name, jpeg);

        String previous = user.getCoverPhotoKey();
        user.setCoverPhotoKey(stored.path());
        String url = baseUrl() + "/media/profile/" + user.getId() + "/" + name;
        user.setCoverPhotoUrl(url);
        if (previous != null && !previous.equals(stored.path())) {
            storage.deleteQuietly(previous);
        }
        log.info("COVER PHOTO: saved for user {} ({} KB)", user.getId(), Math.max(1, jpeg.length / 1024));
        return url;
    }

    /** Removes the stored cover photo, if this user has one of ours. */
    public void removeCover(User user) {
        String key = user.getCoverPhotoKey();
        if (key != null) {
            storage.deleteQuietly(key);
        }
        user.setCoverPhotoKey(null);
        user.setCoverPhotoUrl(null);
    }

    /** Removes the stored picture, if this user has one of ours. */
    public void remove(User user) {
        String key = user.getProfilePictureKey();
        if (key != null) {
            storage.deleteQuietly(key);
        }
        user.setProfilePictureKey(null);
    }

    /** The bytes of a stored picture, or null when there is none at this address. */
    public byte[] open(String userId, String fileName) {
        if (userId == null || fileName == null
                || !SAFE_ID.matcher(userId).matches() || !PICTURE_NAME.matcher(fileName).matches()) {
            return null;
        }
        try {
            return storage.download(folder + "/" + userId + "/" + fileName);
        } catch (CustomException e) {
            return null;
        }
    }

    private String baseUrl() {
        if (publicBaseUrl != null && !publicBaseUrl.isBlank()) {
            return publicBaseUrl.trim().replaceAll("/+$", "");
        }
        return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
    }

    private byte[] randomBytes() {
        byte[] b = new byte[16];
        random.nextBytes(b);
        return b;
    }

    /** Decodes, flattens, shrinks and re-encodes as JPEG. Throws a plain message when it is not a usable picture. */
    private byte[] normalise(byte[] bytes) {
        return normalise(bytes, maxEdge);
    }

    private byte[] normalise(byte[] bytes, int edge) {
        if (!looksLikeImage(bytes)) {
            throw new CustomException("Please upload a JPG or PNG picture. If your phone saved the photo in HEIC format, "
                    + "change the camera setting to 'Most compatible' and take the photo again.");
        }
        BufferedImage source = decode(bytes);
        int w = source.getWidth();
        int h = source.getHeight();
        double scale = Math.min(1.0, (double) Math.max(256, edge) / Math.max(w, h));
        int tw = Math.max(1, (int) Math.round(w * scale));
        int th = Math.max(1, (int) Math.round(h * scale));

        BufferedImage out = new BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, tw, th);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(source, 0, 0, tw, th, null);
        } finally {
            g.dispose();
        }
        return jpeg(out);
    }

    private static boolean looksLikeImage(byte[] b) {
        if (b == null || b.length < 12) {
            return false;
        }
        boolean jpeg = (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
        boolean png = (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
        return jpeg || png;
    }

    private static BufferedImage decode(byte[] bytes) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new CustomException("We couldn't read that picture. Please choose a different one.");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels > MAX_PIXELS) {
                    throw new CustomException("That picture is too large in pixels. Please choose a smaller one.");
                }
                BufferedImage image = reader.read(0);
                if (image == null) {
                    throw new CustomException("We couldn't read that picture. Please choose a different one.");
                }
                return image;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof CustomException custom) {
                throw custom;
            }
            throw new CustomException("We couldn't read that picture. Please choose a different one.");
        }
    }

    private static byte[] jpeg(BufferedImage image) {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            throw new CustomException("We couldn't save your profile picture. Please try again.");
        }
        ImageWriter writer = writers.next();
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
             MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.88f);
            writer.setOutput(out);
            writer.write(null, new IIOImage(image, null, null), param);
            out.flush();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new CustomException("We couldn't save your profile picture. Please try again.");
        } finally {
            writer.dispose();
        }
    }
}
