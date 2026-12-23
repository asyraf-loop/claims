package claims;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.sql.Types;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static java.nio.charset.StandardCharsets.US_ASCII;

@Repository
class ClaimEvidence {
    private static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    private static final int MAX_FILES_PER_CLAIM = 10;
    private static final byte[] PDF_HEADER = "%PDF-".getBytes(US_ASCII);
    private static final byte[] PNG_HEADER = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};
    private static final byte[] JPEG_HEADER = {(byte) 0xff, (byte) 0xd8, (byte) 0xff};

    record FileInfo(UUID id, String fileName, int sizeBytes) {}
    record Download(String fileName, byte[] bytes) {}

    private final JdbcClient jdbc;

    ClaimEvidence(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    UUID store(UUID claimId, MultipartFile file) {
        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a file that is not empty.");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "Evidence must be 5 MB or smaller.");
        }
        int count = jdbc.sql("select count(*) from claim_evidence where claim_id = :claim")
                .param("claim", claimId).query(Integer.class).single();
        if (count >= MAX_FILES_PER_CLAIM) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This claim already has 10 evidence files.");
        }

        String name = file.getOriginalFilename();
        String baseName = name == null ? "" : name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        int extensionStart = baseName.lastIndexOf('.');
        if (extensionStart <= 0) {
            throw unsupported();
        }

        String extension = baseName.substring(extensionStart + 1).toLowerCase(Locale.ROOT);
        byte[] expectedHeader = switch (extension) {
            case "pdf" -> PDF_HEADER;
            case "png" -> PNG_HEADER;
            case "jpg", "jpeg" -> JPEG_HEADER;
            default -> throw unsupported();
        };
        byte[] bytes = read(file);
        if (bytes.length <= expectedHeader.length
                || !Arrays.equals(bytes, 0, expectedHeader.length, expectedHeader, 0, expectedHeader.length)) {
            throw unsupported();
        }
        String fileName = displayName(baseName.substring(0, extensionStart), extension);

        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into claim_evidence (claim_id, id, file_name, size_bytes, file_content)
                values (:claim, :id, :name, :size, :bytes)
                """).param("claim", claimId).param("id", id).param("name", fileName)
                .param("size", bytes.length).param("bytes", bytes, Types.BLOB).update();
        return id;
    }

    Map<UUID, FileInfo> metadata(UUID claimId) {
        return jdbc.sql("select id, file_name, size_bytes from claim_evidence where claim_id = :claim")
                .param("claim", claimId)
                .query((row, index) -> new FileInfo(row.getObject("id", UUID.class),
                        row.getString("file_name"), row.getInt("size_bytes")))
                .list().stream().collect(Collectors.toMap(FileInfo::id, info -> info));
    }

    Download download(UUID claimId, UUID id) {
        return jdbc.sql("""
                select file_name, file_content from claim_evidence where claim_id = :claim and id = :id
                """).param("claim", claimId).param("id", id)
                .query((row, index) -> new Download(row.getString("file_name"), row.getBytes("file_content")))
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Evidence not found."));
    }

    private static String displayName(String base, String extension) {
        String sanitized = base.replaceAll("[^A-Za-z0-9 _-]", "_").strip().replaceFirst("^[-_]+", "");
        if (sanitized.isBlank()) {
            sanitized = "evidence";
        }
        return sanitized.substring(0, Math.min(sanitized.length(), 110)) + "." + extension;
    }

    private static byte[] read(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException failure) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read the uploaded file.", failure);
        }
    }

    private static ResponseStatusException unsupported() {
        return new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Choose a valid PDF, PNG or JPEG file.");
    }
}
