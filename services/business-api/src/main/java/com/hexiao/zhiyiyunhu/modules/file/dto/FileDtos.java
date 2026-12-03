package com.hexiao.zhiyiyunhu.modules.file.dto;

import java.util.List;

public final class FileDtos {

    private FileDtos() {
    }

    public record UploadResponse(Long id, String originalName, String contentType, long sizeBytes,
                                 String sha256, String status) {
    }

    public record FileView(Long id, String originalName, String contentType, long sizeBytes,
                           String status, String createdAt) {
    }
}
