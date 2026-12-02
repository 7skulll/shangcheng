package com.shangcheng.mall.user.dev;

import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Profile({"dev", "test"})
@RestController
@RequestMapping("/api/v1/dev/auth")
public class DevAuthController {

    private final DevAuthTokenService tokenService;
    private final AuthContext authContext;

    public DevAuthController(DevAuthTokenService tokenService, AuthContext authContext) {
        this.tokenService = tokenService;
        this.authContext = authContext;
    }

    @PostMapping("/token")
    public DevAuthTokenService.IssuedToken issueToken(@Valid @RequestBody IssueTokenRequest request) {
        return tokenService.issueToken(request.username(), request.role());
    }

    @GetMapping("/me")
    public AuthenticatedUser currentUser() {
        return authContext.requireCurrentUser();
    }

    public record IssueTokenRequest(@NotBlank String username, @NotNull UserRole role) {
    }
}
