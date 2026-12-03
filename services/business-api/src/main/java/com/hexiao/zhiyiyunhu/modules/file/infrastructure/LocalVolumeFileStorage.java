package com.hexiao.zhiyiyunhu.modules.file.infrastructure;

import com.hexiao.zhiyiyunhu.modules.file.application.PrivateFileStorage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 本地私有卷实现。
 * 存储键形如 2026/12/03/<uuid>.<ext>，由服务端生成；扩展名白名单校验后拼接。
 * 所有路径解析后都验证是否仍位于根目录内，拒绝穿越。
 */
@Component
public class LocalVolumeFileStorage implements PrivateFileStorage {

    private static final Pattern SAFE_EXT = Pattern.compile("^[a-z0-9]{1,8}$");

    private final Path root;
    private final Clock clock;

    public LocalVolumeFileStorage(@Value("${zyyh.storage.root:./data/files}") String rootDir, Clock clock)
            throws IOException {
        this.root = Path.of(rootDir).toAbsolutePath().normalize();
        Files.createDirectories(this.root);
        this.clock = clock;
    }

    @Override
    public Stored store(InputStream content, String suggestedExtension) {
        LocalDate today = LocalDate.now(clock);
        String ext = normalizeExtension(suggestedExtension);
        String key = String.format("%04d/%02d/%02d/%s%s",
                today.getYear(), today.getMonthValue(), today.getDayOfMonth(),
                UUID.randomUUID().toString().replace("-", ""),
                ext.isEmpty() ? "" : "." + ext);
        Path target = resolve(key);
        Path temp = target.resolveSibling(target.getFileName() + ".part");
        try {
            Files.createDirectories(target.getParent());
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long size;
            try (DigestInputStream in = new DigestInputStream(content, digest)) {
                size = Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            // 先在临时文件上完成校验，再原子移动到最终位置，避免读到半截文件
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return new Stored(key, HexFormat.of().formatHex(digest.digest()), size);
        } catch (Exception e) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
                // 清理临时文件失败不掩盖原始异常
            }
            throw new IllegalStateException("文件写入失败", e);
        }
    }

    @Override
    public InputStream open(String storedKey) {
        try {
            return Files.newInputStream(resolve(storedKey));
        } catch (IOException e) {
            throw new IllegalStateException("文件读取失败", e);
        }
    }

    @Override
    public void delete(String storedKey) {
        try {
            Files.deleteIfExists(resolve(storedKey));
        } catch (IOException ignored) {
            // 删除失败交由清理任务重试
        }
    }

    @Override
    public Path root() {
        return root;
    }

    /** 解析后必须仍在根目录内，否则视为非法键。 */
    private Path resolve(String key) {
        Path path = root.resolve(key).normalize();
        if (!path.startsWith(root)) {
            throw new IllegalArgumentException("非法存储键");
        }
        return path;
    }

    private String normalizeExtension(String extension) {
        if (extension == null) {
            return "";
        }
        String ext = extension.toLowerCase().replace(".", "");
        return SAFE_EXT.matcher(ext).matches() ? ext : "";
    }
}
