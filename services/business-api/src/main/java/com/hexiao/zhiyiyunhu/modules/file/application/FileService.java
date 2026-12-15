package com.hexiao.zhiyiyunhu.modules.file.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi;
import com.hexiao.zhiyiyunhu.modules.file.domain.FileObject;
import com.hexiao.zhiyiyunhu.modules.file.infrastructure.FileObjectMapper;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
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

    /** 不同用途使用独立白名单，知识文件格式不会反向放宽报告输入。 */
    private static final Map<String, Set<String>> REPORT_ALLOWED = Map.of(
            "pdf", Set.of("application/pdf"),
            "png", Set.of("image/png"),
            "jpg", Set.of("image/jpeg"),
            "jpeg", Set.of("image/jpeg"),
            "txt", Set.of("text/plain", "application/octet-stream"));
    private static final Map<String, Set<String>> KNOWLEDGE_ALLOWED = Map.of(
            "pdf", Set.of("application/pdf"),
            "docx", Set.of("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            "md", Set.of("text/markdown", "text/x-markdown", "text/plain", "application/octet-stream"),
            "txt", Set.of("text/plain", "application/octet-stream"));
    private static final Set<String> PURPOSES = Set.of("REPORT_INPUT", "KNOWLEDGE_SOURCE");

    private static final long MAX_BYTES = 20L * 1024 * 1024;
    private static final int KNOWLEDGE_TEXT_MAX_BYTES = 512 * 1024;
    private static final int KNOWLEDGE_TEXT_MAX_CHARS = 200_000;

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
        String normalizedPurpose = purpose == null || purpose.isBlank() ? "REPORT_INPUT" : purpose;
        if (!PURPOSES.contains(normalizedPurpose)) {
            throw BusinessException.invalid("文件用途无效");
        }
        validateType(normalizedPurpose, ext, file.getContentType(), file.getSize());

        PrivateFileStorage.Stored stored;
        try (BufferedInputStream in = new BufferedInputStream(file.getInputStream())) {
            if (isKnowledgeText(normalizedPurpose, ext)) {
                // 文本原件有独立的小文件、UTF-8 和 UTF-16 字符上限，不能走 20 MiB 二进制通道。
                byte[] content = readKnowledgeText(in);
                stored = storage.store(new ByteArrayInputStream(content), ext);
            } else {
                validateKnowledgeMagic(normalizedPurpose, ext, in);
                stored = storage.store(in, ext);
            }
        } catch (IOException e) {
            throw new IllegalStateException("读取上传内容失败", e);
        }

        FileObject object = new FileObject();
        object.setStorageKey(stored.key());
        object.setOriginalName(originalName);
        object.setContentType(normalizeContentType(file.getContentType()));
        object.setSizeBytes(stored.size());
        object.setSha256(stored.sha256());
        object.setPurpose(normalizedPurpose);
        object.setOwnerUserId(actorId);
        object.setStatus(FileObject.STAGED);
        try {
            mapper.insert(object);
        } catch (RuntimeException e) {
            // 不写库成功就不能留下无 STAGED 记录、清理任务无法发现的物理孤儿。
            storage.delete(stored.key());
            throw e;
        }
        return toMeta(object);
    }

    /** 绑定到业务对象后标记 ATTACHED；只有在调用方事务内执行才保证一致。 */
    @Transactional
    public void attach(Long actorId, String purpose, String businessType, Long businessId, List<Long> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) {
            return;
        }
        if (new java.util.HashSet<>(fileIds).size() != fileIds.size()) {
            throw BusinessException.invalid("文件列表不能包含重复项");
        }
        for (Long fileId : fileIds) {
            FileObject object = mapper.selectById(fileId);
            if (object == null) {
                throw BusinessException.notFound("文件不存在：" + fileId);
            }
            if (!purpose.equals(object.getPurpose())) {
                throw BusinessException.forbidden("文件用途与当前业务不匹配");
            }
            if (FileObject.ATTACHED.equals(object.getStatus())) {
                if (!java.util.Objects.equals(object.getBusinessType(), businessType)
                        || !java.util.Objects.equals(object.getBusinessId(), businessId)) {
                    throw BusinessException.conflict("文件已绑定到其他业务对象");
                }
                continue;
            }
            if (!FileObject.STAGED.equals(object.getStatus()) || !actorId.equals(object.getOwnerUserId())) {
                throw BusinessException.notFound("文件不存在或无权使用");
            }
            int updated = mapper.update(null, Wrappers.<FileObject>update()
                    .eq("id", fileId)
                    .eq("status", FileObject.STAGED)
                    .eq("owner_user_id", actorId)
                    .eq("purpose", purpose)
                    .set("business_type", businessType)
                    .set("business_id", businessId)
                    .set("status", FileObject.ATTACHED)
                    .set("attached_at", LocalDateTime.now(clock)));
            if (updated != 1 && !isAttachedTo(fileId, businessType, businessId)) {
                throw BusinessException.conflict("文件绑定发生并发冲突，请刷新后重试");
            }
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
    public InputStream openStream(Long fileId) {
        return openStream(requireObject(fileId));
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

    private void validateType(String purpose, String ext, String contentType, long size) {
        Map<String, Set<String>> whitelist = "KNOWLEDGE_SOURCE".equals(purpose) ? KNOWLEDGE_ALLOWED : REPORT_ALLOWED;
        Set<String> allowedTypes = whitelist.get(ext);
        if (allowedTypes == null) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, "不支持的文件类型：" + (ext.isEmpty() ? "未知" : ext));
        }
        String normalized = normalizeContentType(contentType);
        if (!allowedTypes.contains(normalized)) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                    "文件内容类型与扩展名不匹配：" + normalized);
        }
        if (size <= 0) {
            throw BusinessException.invalid("文件内容为空");
        }
        if (isKnowledgeText(purpose, ext) && size > KNOWLEDGE_TEXT_MAX_BYTES) {
            throw new BusinessException(ErrorCode.PAYLOAD_TOO_LARGE, "Markdown/TXT 文件不能超过 512 KiB");
        }
    }

    private boolean isKnowledgeText(String purpose, String ext) {
        return "KNOWLEDGE_SOURCE".equals(purpose) && ("md".equals(ext) || "txt".equals(ext));
    }

    private byte[] readKnowledgeText(InputStream in) throws IOException {
        byte[] content = in.readNBytes(KNOWLEDGE_TEXT_MAX_BYTES + 1);
        if (content.length > KNOWLEDGE_TEXT_MAX_BYTES) {
            throw new BusinessException(ErrorCode.PAYLOAD_TOO_LARGE, "Markdown/TXT 文件不能超过 512 KiB");
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException e) {
            throw BusinessException.invalid("Markdown/TXT 必须使用 UTF-8 编码");
        }
        if (text.isBlank()) {
            throw BusinessException.invalid("知识正文不能为空");
        }
        if (text.length() > KNOWLEDGE_TEXT_MAX_CHARS) {
            throw new BusinessException(ErrorCode.PAYLOAD_TOO_LARGE,
                    "知识正文不能超过 200,000 个 UTF-16 代码单元");
        }
        return content;
    }

    /** PDF/DOCX 同时检查扩展名、声明类型与真实文件头；旧 DOC 和非 PDF/ZIP 内容直接拒绝。 */
    private void validateKnowledgeMagic(String purpose, String ext, BufferedInputStream in) throws IOException {
        if (!"KNOWLEDGE_SOURCE".equals(purpose) || (!"pdf".equals(ext) && !"docx".equals(ext))) {
            return;
        }
        in.mark(8);
        byte[] header = in.readNBytes(8);
        in.reset();
        boolean valid = "pdf".equals(ext)
                ? header.length >= 5 && header[0] == '%' && header[1] == 'P'
                    && header[2] == 'D' && header[3] == 'F' && header[4] == '-'
                : header.length >= 4 && header[0] == 'P' && header[1] == 'K'
                    && header[2] == 3 && header[3] == 4;
        if (!valid) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, "文件真实内容与扩展名不匹配");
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
