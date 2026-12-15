package com.hexiao.zhiyiyunhu.modules.file.application;

import com.hexiao.zhiyiyunhu.modules.file.api.FileBusinessAccessHandler;
import com.hexiao.zhiyiyunhu.modules.file.domain.FileObject;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class FileAccessAuthorization {

    private final Map<String, FileBusinessAccessHandler> handlers;

    public FileAccessAuthorization(List<FileBusinessAccessHandler> handlers) {
        this.handlers = handlers.stream().collect(Collectors.toUnmodifiableMap(
                FileBusinessAccessHandler::businessType, Function.identity()));
    }

    public void requireReadable(CurrentUserView actor, FileObject object) {
        if (FileObject.STAGED.equals(object.getStatus())) {
            if (!object.getOwnerUserId().equals(actor.id())) {
                throw BusinessException.notFound("文件不存在或无权访问");
            }
            return;
        }
        if (!FileObject.ATTACHED.equals(object.getStatus()) || object.getBusinessId() == null) {
            throw BusinessException.notFound("文件不存在或无权访问");
        }
        FileBusinessAccessHandler handler = handlers.get(object.getBusinessType());
        if (handler == null) {
            throw BusinessException.notFound("文件不存在或无权访问");
        }
        handler.requireReadable(actor, object.getBusinessId(), object.getId());
    }
}
