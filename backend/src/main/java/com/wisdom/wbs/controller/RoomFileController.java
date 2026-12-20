package com.wisdom.wbs.controller;

import com.wisdom.wbs.entity.Room;
import com.wisdom.wbs.entity.RoomFile;
import com.wisdom.wbs.entity.User;
import com.wisdom.wbs.repository.RoomFileRepository;
import com.wisdom.wbs.repository.RoomMessageRepository;
import com.wisdom.wbs.repository.RoomRepository;
import com.wisdom.wbs.repository.UserRepository;
import com.wisdom.wbs.security.RoomPermissionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class RoomFileController {

    private final RoomFileRepository roomFileRepository;
    private final RoomMessageRepository roomMessageRepository;
    private final UserRepository userRepository;
    private final RoomRepository roomRepository;
    private final RoomPermissionService permissionService;

    @org.springframework.beans.factory.annotation.Value("${app.base-url}")
    private String baseUrl;

    @GetMapping("/uploads/{fileName:.+}")
    public ResponseEntity<Resource> serveUpload(@PathVariable String fileName, Authentication authentication) {
        if (authentication == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in to access uploaded files.");
        }
        if (fileName.contains("/") || fileName.contains("\\") || fileName.equals(".") || fileName.equals("..")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        Path root = Paths.get(System.getProperty("user.dir"), "uploads").toAbsolutePath().normalize();
        Path path = root.resolve(fileName).normalize();
        if (!path.startsWith(root) || !Files.isRegularFile(path)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        roomFileRepository.findFirstByFileUrlEndingWith("/" + fileName).ifPresent(roomFile ->
                permissionService.assertCanRead(roomFile.getRoomId(), authentication.getName()));
        try {
            Resource resource = new UrlResource(path.toUri());
            MediaType contentType = roomFileRepository.findFirstByFileUrlEndingWith("/" + fileName)
                    .map(RoomFile::getFileType)
                    .filter(value -> value != null && !value.isBlank())
                    .map(value -> {
                        try {
                            return MediaType.parseMediaType(value);
                        } catch (IllegalArgumentException ignored) {
                            return MediaType.APPLICATION_OCTET_STREAM;
                        }
                    })
                    .orElseGet(() -> {
                        try {
                            return MediaType.parseMediaType(Files.probeContentType(path));
                        } catch (Exception ignored) {
                            return MediaType.APPLICATION_OCTET_STREAM;
                        }
                    });
            return ResponseEntity.ok()
                    .contentType(contentType)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename*=UTF-8''"
                            + java.net.URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20"))
                    .body(resource);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read uploaded file.", e);
        }
    }

    @GetMapping("/api/rooms/{roomId}/files")
    public ResponseEntity<List<RoomFile>> getRoomFiles(@PathVariable UUID roomId, Authentication authentication) {
        permissionService.assertCanRead(roomId, authentication.getName());
        log.info("Tải danh sách file cho phòng: {}", roomId);
        return ResponseEntity.ok(roomFileRepository.findByRoomIdOrderByCreatedAtDesc(roomId));
    }

    @GetMapping("/api/workspaces/{workspaceId}/files")
    public ResponseEntity<List<RoomFile>> getWorkspaceFiles(@PathVariable UUID workspaceId, Authentication authentication) {
        permissionService.assertCanReadWorkspace(workspaceId, authentication.getName());
        List<UUID> roomIds = roomRepository.findByProjectWorkspaceId(workspaceId)
                .stream()
                .map(Room::getId)
                .toList();
        if (roomIds.isEmpty()) {
            return ResponseEntity.ok(List.of());
        }
        return ResponseEntity.ok(roomFileRepository.findByRoomIdInOrderByCreatedAtDesc(roomIds).stream()
                .filter(file -> permissionService.canRead(file.getRoomId(), authentication.getName()))
                .toList());
    }

    @PostMapping("/api/rooms/{roomId}/files")
    public ResponseEntity<?> uploadFile(
            @PathVariable UUID roomId,
            @RequestParam("file") MultipartFile file,
            Principal principal) {

        permissionService.assertCanEdit(roomId, principal.getName());

        if (file.isEmpty()) {
            return ResponseEntity.badRequest().body("File upload không được để trống");
        }

        try {
            String uploadDirPath = System.getProperty("user.dir") + File.separator + "uploads";
            File dir = new File(uploadDirPath);
            if (!dir.exists()) dir.mkdirs();

            String uniqueName = UUID.randomUUID() + "_" + file.getOriginalFilename();
            File destFile = new File(dir, uniqueName);
            file.transferTo(destFile);

            String fileUrl = baseUrl + "/uploads/" + uniqueName;

            String uploaderName = "Wisdom";
            if (principal != null) {
                uploaderName = userRepository.findByEmail(principal.getName())
                        .map(User::getFullName)
                        .orElse(principal.getName());
            }

            RoomFile roomFile = RoomFile.builder()
                    .roomId(roomId)
                    .fileName(file.getOriginalFilename())
                    .fileUrl(fileUrl)
                    .fileType(file.getContentType())
                    .fileSize(file.getSize())
                    .uploadedByName(uploaderName)
                    .createdAt(Instant.now())
                    .build();

            RoomFile saved = roomFileRepository.save(roomFile);
            log.info("Đã lưu file thành công vào DB với ID: {}", saved.getId());
            return ResponseEntity.ok(saved);

        } catch (IOException e) {
            log.error("Lỗi lưu file upload: ", e);
            return ResponseEntity.internalServerError().body("Không thể lưu file trên Server");
        }
    }

    @PatchMapping("/api/rooms/{roomId}/files/{fileId}")
    public ResponseEntity<RoomFile> renameFile(
            @PathVariable UUID roomId,
            @PathVariable UUID fileId,
            @RequestBody Map<String, String> body,
            Authentication authentication) {
        permissionService.assertCanEdit(roomId, authentication.getName());
        String newName = body.getOrDefault("fileName", "").trim();
        if (newName.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        return roomFileRepository.findById(fileId).map(roomFile -> {
            if (!roomId.equals(roomFile.getRoomId())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "File does not exist in this room.");
            }
            roomFile.setFileName(newName);
            return ResponseEntity.ok(roomFileRepository.save(roomFile));
        }).orElse(ResponseEntity.notFound().build());
    }

    @Transactional
    @DeleteMapping("/api/rooms/{roomId}/files/{fileId}")
    public ResponseEntity<?> deleteFile(@PathVariable UUID roomId, @PathVariable UUID fileId, Authentication authentication) {
        permissionService.assertCanEdit(roomId, authentication.getName());
        return roomFileRepository.findById(fileId).map(roomFile -> {
            if (!roomId.equals(roomFile.getRoomId())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "File does not exist in this room.");
            }
            roomMessageRepository.clearAttachmentFileId(fileId);
            if (roomFile.getFileUrl() != null) {
                String storedName = roomFile.getFileUrl().substring(roomFile.getFileUrl().lastIndexOf('/') + 1);
                File physicalFile = new File(System.getProperty("user.dir") + File.separator + "uploads", storedName);
                if (physicalFile.exists()) {
                    physicalFile.delete();
                }
            }
            roomFileRepository.delete(roomFile);
            return ResponseEntity.noContent().build();
        }).orElse(ResponseEntity.notFound().build());
    }
}