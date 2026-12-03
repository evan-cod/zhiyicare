package com.hexiao.zhiyiyunhu.modules.identity.dto;

import java.util.List;

public record MeResponse(Long id, String username, String displayName, List<String> roles,
                         List<String> permissions) {
}
