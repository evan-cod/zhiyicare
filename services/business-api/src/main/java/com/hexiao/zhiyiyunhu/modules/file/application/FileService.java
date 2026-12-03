package com.hexiao.zhiyiyunhu.modules.file.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi;
import com.hexiao.zhiyiyunhu.modules.file.domain.FileObject;
import com.hexiao.zhiyiyunhu.modules.file.infrastructure.FileObjectMapper;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class FileService implements FileAccessApi {

    /** 允许的扩展名与探测到的类型前缀；不在表内一律拒绝。 */
    private static final Map<String, Set<String>> ALLOWED = Map.of(
            "pdf", Set.of("application/pdf"),
            "png", Set.of("image/png"),
            "jpg", Set.of("image/jpeg"),
            "jpeg", Set.of("image/jpeg"),
            "webp", Set.of("image/webp"),
            "heic", Set.of("image/heic", "image/heif", "application/octet-stream"),
            "txt", Set.of("text/plain", "application/octet-stream"));

    private static final long MAX_BYTES = 20L * 1024 * 1024;

    private final FileObjectMapper mapper;
    private final PrivateFileStorage storage;
    private final Clock clock;

    public FileService(FileObjectMapper mapper, PrivateFileStorage storage, Clock clock) {
        this.mapper = mapper;
        this.storage = storage;
        this.clock = clock;
    }

    /**
     * 暂存上传：写私有卷并登记 STAGED 记录。
     * 文件此时还不属于任何业务对象，绑定由报告/知识模块显式完成。
     */
    public FileMeta stage(Long actorId, MultipartFile file, String purpose) {
        if (file == null || file.isEmpty()) {
            throw BusinessException.invalid("请选择要上传的文件");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new BusinessException(ErrorCode.PAYLOAD_TOO_LARGE, "单个文件不能超过 20 MiB");
        }
        String originalName = sanitizeName(file.getOriginalFilename());
        String ext = extensionOf(originalName);
        validateType(ext, file.getContentType(), file.getSize());

        PrivateFileStorage.Stored stored;
        try (InputStream in = new BufferedInputStream(file.getInputStream())) {
            stored = storage.store(in, ext);
        } catch (IOException e) {
            throw new IllegalStateException("读取上传内容失败", e);
        }

        FileObject object = new FileObject();
        object.setStorageKey(stored.key());
        object.setOriginalName(originalName);
        object.setContentType(normalizeContentType(file.getContentType()));
        object.setSizeBytes(stored.size());
        object.setSha256(stored.sha256());
        object.setPurpose(purpose == null || purpose.isBlank() ? "REPORT_INPUT" : purpose);
        object.setOwnerUserId(actorId);
        object.setStatus(FileObject.STAGED);
        mapper.insert(object);
        return toMeta(object);
    }

    /** 绑定到业务对象后标记 ATTACHED；只有在调用方事务内执行才保证一致。 */
    @Transactional
    public void attach(String businessType, Long businessId, List<Long> fileIds) {
        for (Long fileId : fileIds) {
            FileObject object = mapper.selectById(fileId);
            if (object == null) {
                throw BusinessException.notFound("文件不存在：" + fileId);
            }
            if (FileObject.ATTACHED.equals(object.getStatus())) {
                // 已绑定到别处不能重复绑定，避免把他人文件挪进自己的报告
                if (object.getBusinessId() != null && !object.getBusinessId().equals(businessId)) {
                    throw BusinessException.conflict("文件已绑定到其他业务对象");
                }
                continue;
            }
            object.setBusinessType(businessType);
            object.setBusinessId(businessId);
            object.setStatus(FileObject.ATTACHED);
            object.setAttachedAt(LocalDateTime.now(clock));
            mapper.updateById(object);
        }
    }

    @Override
    public Optional<FileMeta> find(Long fileId) {
        return Optional.ofNullable(mapper.selectById(fileId)).map(this::toMeta);
    }

    @Override
    public boolean isAttachedTo(Long fileId, String businessType, Long businessId) {
        FileObject object = mapper.selectById(fileId);
        return object != null
                && FileObject.ATTACHED.equals(object.getStatus())
                && java.util.Objects.equals(object.getBusinessType(), businessType)
                && java.util.Objects.equals(object.getBusinessId(), businessId);
    }

    @Override
    public List<FileMeta> requireAttached(String businessType, Long businessId, List<Long> fileIds) {
        List<FileMeta> result = new ArrayList<>();
        for (Long fileId : fileIds) {
            FileObject object = mapper.selectById(fileId);
            if (object == null || !isAttachedTo(fileId, businessType, businessId)) {
                throw BusinessException.rule("文件未与当前业务对象绑定：" + fileId);
            }
            result.add(toMeta(object));
        }
        return result;
    }

    @Override
    public InputStream openStream(Long fileId) {
        FileObject object = mapper.selectById(fileId);
        if (object == null) {
            throw BusinessException.notFound("文件不存在");
        }
        return storage.open(object.getStorageKey());
    }

    public InputStream openStream(FileObject object) {
        return storage.open(object.getStorageKey());
    }

    public FileObject requireObject(Long fileId) {
        FileObject object = mapper.selectById(fileId);
        if (object == null) {
            throw BusinessException.notFound("文件不存在");
        }
        return object;
    }

    /** 清理超期未绑定的暂存文件；只处理无业务引用且超过保留期的对象。 */
    @Transactional
    public int purgeStagedOlderThan(LocalDateTime cutoff, int limit) {
        List<FileObject> candidates = mapper.selectList(Wrappers.<FileObject>lambdaQuery()
                .eq(FileObject::getStatus, FileObject.STAGED)
                .lt(FileObject::getCreatedAt, cutoff)
                .last("LIMIT " + Math.max(1, Math.min(limit, 200))));
        for (FileObject object : candidates) {
            storage.delete(object.getStorageKey());
            mapper.deleteById(object.getId());
        }
        return candidates.size();
    }

    private void validateType(String ext, String contentType, long size) {
        Set<String> allowedTypes = ALLOWED.get(ext);
        if (allowedTypes == null) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, "不支持的文件类型：" + (ext.isEmpty() ? "未知" : ext));
        }
        String normalized = normalizeContentType(contentType);
        if (!allowedTypes.contains(normalized) && !normalized.startsWith("image/")) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                    "文件内容类型与扩展名不匹配：" + normalized);
        }
        if (size <= 0) {
            throw BusinessException.invalid("文件内容为空");
        }
    }

    private String normalizeContentType(String contentType) {
        return contentType == null ? "application/octet-stream" : contentType.toLowerCase(Locale.ROOT).split(";")[0].trim();
    }

    /** 只保留基名，去掉路径分隔符与控制字符，避免把客户端路径写进元数据。 */
    private String sanitizeName(String name) {
        if (name == null || name.isBlank()) {
            return "upload";
        }
        String base = name.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1);
        base = base.replaceAll("[\\p{Cntrl}]", "").trim();
        if (base.isEmpty() || base.equals(".") || base.equals("..")) {
            return "upload";
        }
        return base.length() > 200 ? base.substring(base.length() - 200) : base;
    }

    private String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 || dot == name.length() - 1 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private FileMeta toMeta(FileObject object) {
        return new FileMeta(object.getId(), object.getOriginalName(), object.getContentType(),
                object.getSizeBytes() == null ? 0 : object.getSizeBytes(), object.getSha256(),
                object.getStatus(), object.getOwnerUserId());
    }
}
