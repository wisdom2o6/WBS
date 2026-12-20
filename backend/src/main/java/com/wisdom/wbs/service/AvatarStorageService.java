package com.wisdom.wbs.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

@Service
public class AvatarStorageService {

    private static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final Pattern CLOUD_NAME = Pattern.compile("[a-zA-Z0-9_-]+");
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Value("${avatar.cloudinary.cloud-name:}")
    private String cloudName;

    @org.springframework.beans.factory.annotation.Value("${avatar.cloudinary.api-key:}")
    private String apiKey;

    @org.springframework.beans.factory.annotation.Value("${avatar.cloudinary.api-secret:}")
    private String apiSecret;

    public AvatarStorageService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public StoredAvatar store(MultipartFile file) {
        requireConfigured();
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Avatar must be a non-empty image no larger than 5 MB.");
        }

        byte[] content;
        try {
            content = file.getBytes();
            if (ImageIO.read(new java.io.ByteArrayInputStream(content)) == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Avatar must be a valid PNG or JPEG image.");
            }
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read the avatar image.", e);
        }
        String contentType = detectedContentType(content);
        if (!"image/png".equals(contentType) && !"image/jpeg".equals(contentType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Avatar must be a PNG or JPEG image.");
        }

        long timestamp = System.currentTimeMillis() / 1000;
        String publicId = UUID.randomUUID().toString();
        String signature = signature("folder=wbs-avatars&public_id=" + publicId + "&timestamp=" + timestamp);
        String boundary = "WbsAvatar" + UUID.randomUUID().toString().replace("-", "");
        byte[] body = multipart(boundary, content, contentType, publicId, timestamp, signature, apiKey, false);
        HttpRequest request = HttpRequest.newBuilder(uploadUri())
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Avatar storage rejected the upload.");
            }
            JsonNode json = objectMapper.readTree(response.body());
            String url = json.path("secure_url").asText("");
            String returnedPublicId = json.path("public_id").asText("");
            if (url.isBlank() || returnedPublicId.isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Avatar storage returned an incomplete response.");
            }
            return new StoredAvatar(url, returnedPublicId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Avatar storage request was interrupted.", e);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Avatar storage is unavailable.", e);
        }
    }

    public void delete(String publicId) {
        if (publicId == null || publicId.isBlank()) return;
        requireConfigured();
        long timestamp = System.currentTimeMillis() / 1000;
        String signature = signature("public_id=" + publicId + "&timestamp=" + timestamp);
        String boundary = "WbsAvatar" + UUID.randomUUID().toString().replace("-", "");
        byte[] body = multipart(boundary, null, null, publicId, timestamp, signature, apiKey, true);
        HttpRequest request = HttpRequest.newBuilder(URI.create(
                        "https://api.cloudinary.com/v1_1/" + cloudName + "/image/destroy"))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Avatar storage rejected the delete request.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Avatar storage request was interrupted.", e);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Avatar storage is unavailable.", e);
        }
    }

    private void requireConfigured() {
        if (cloudName == null || !CLOUD_NAME.matcher(cloudName).matches()
                || apiKey == null || apiKey.isBlank()
                || apiSecret == null || apiSecret.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Avatar storage is not configured. Set AVATAR_CLOUDINARY_CLOUD_NAME, AVATAR_CLOUDINARY_API_KEY and AVATAR_CLOUDINARY_API_SECRET.");
        }
    }

    private URI uploadUri() {
        return URI.create("https://api.cloudinary.com/v1_1/" + cloudName + "/image/upload");
    }

    private String signature(String parameters) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1")
                    .digest((parameters + apiSecret).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 is unavailable.", e);
        }
    }

    private static byte[] multipart(
            String boundary,
            byte[] file,
            String contentType,
            String publicId,
            long timestamp,
            String signature,
            String apiKey,
            boolean destroy) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!destroy) {
                field(out, boundary, "folder", "wbs-avatars");
                field(out, boundary, "file", "data:" + contentType + ";base64,"
                        + java.util.Base64.getEncoder().encodeToString(file));
            }
            field(out, boundary, "public_id", publicId);
            field(out, boundary, "timestamp", Long.toString(timestamp));
            field(out, boundary, "api_key", apiKey);
            field(out, boundary, "signature", signature);
            if (destroy) field(out, boundary, "invalidate", "true");
            out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Could not encode avatar request.", e);
        }
    }

    private static void field(ByteArrayOutputStream out, String boundary, String name, String value) throws IOException {
        out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        out.write(value.getBytes(StandardCharsets.UTF_8));
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private static String detectedContentType(byte[] bytes) {
        if (bytes.length >= 8 && (bytes[0] & 0xff) == 0x89 && bytes[1] == 'P'
                && bytes[2] == 'N' && bytes[3] == 'G') return "image/png";
        if (bytes.length >= 3 && (bytes[0] & 0xff) == 0xff
                && (bytes[1] & 0xff) == 0xd8 && (bytes[2] & 0xff) == 0xff) return "image/jpeg";
        return "application/octet-stream";
    }

    public record StoredAvatar(String url, String publicId) {}
}
