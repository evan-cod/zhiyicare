package com.hexiao.zhiyiyunhu.modules.identity.controller;

import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.modules.identity.dto.LoginRequest;
import com.hexiao.zhiyiyunhu.modules.identity.dto.MeResponse;
import com.hexiao.zhiyiyunhu.platform.security.AuthUser;
import com.hexiao.zhiyiyunhu.platform.security.CurrentUserProvider;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final IdentityApi identityApi;
    private final CurrentUserProvider currentUser;
    private final SecurityContextRepository securityContextRepository;

    public AuthController(IdentityApi identityApi, CurrentUserProvider currentUser,
                          SecurityContextRepository securityContextRepository) {
        this.identityApi = identityApi;
        this.currentUser = currentUser;
        this.securityContextRepository = securityContextRepository;
    }

    /** 供前端读取 CSRF token；同时由 CookieCsrfTokenRepository 下发 XSRF-TOKEN Cookie。 */
    @GetMapping("/csrf")
    public ApiResponse<java.util.Map<String, String>> csrf(CsrfToken token) {
        return ApiResponse.of(java.util.Map.of("token", token.getToken()));
    }

    @PostMapping("/login")
    public ApiResponse<MeResponse> login(@Valid @RequestBody LoginRequest request,
                                         HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        CurrentUserView view = identityApi.authenticate(request.username().trim(), request.password())
                .orElseThrow(() -> new BusinessException(ErrorCode.AUTH_INVALID_CREDENTIALS, "账号或密码错误"));

        // 登录成功后重建会话，避免会话固定
        httpRequest.getSession(true).invalidate();
        httpRequest.getSession(true);

        AuthUser principal = AuthUser.of(view);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, List.of()));
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, httpRequest, httpResponse);
        identityApi.markLogin(view.id());
        return ApiResponse.of(toMe(view));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpServletRequest request) {
        SecurityContextHolder.clearContext();
        jakarta.servlet.http.HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return ApiResponse.of(null);
    }

    @GetMapping("/me")
    public ApiResponse<MeResponse> me() {
        return ApiResponse.of(toMe(currentUser.require()));
    }

    private MeResponse toMe(CurrentUserView view) {
        return new MeResponse(view.id(), view.username(), view.displayName(), view.roles(), view.permissions());
    }
}
