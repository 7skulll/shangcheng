package com.shangcheng.mall.points.web;

import java.util.List;

import com.shangcheng.mall.points.domain.PointsException;
import com.shangcheng.mall.points.service.PointsService;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/points")
public class PointsController {

    private final PointsService pointsService;
    private final AuthContext authContext;

    public PointsController(PointsService pointsService, AuthContext authContext) {
        this.pointsService = pointsService;
        this.authContext = authContext;
    }

    @GetMapping("/account")
    public PointsDtos.PointsAccountResponse myAccount() {
        long userId = authContext.requireCurrentUserId();
        return pointsService.getAccount(userId);
    }

    @GetMapping("/ledger")
    public List<PointsDtos.PointsLedgerItemResponse> myLedger(
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit) {
        long userId = authContext.requireCurrentUserId();
        return pointsService.getLedger(userId, offset, limit);
    }

    @GetMapping("/users/{userId}/account")
    public PointsDtos.PointsAccountResponse userAccount(@PathVariable long userId) {
        requireOwnerOrAdmin(userId);
        return pointsService.getAccount(userId);
    }

    @GetMapping("/users/{userId}/ledger")
    public List<PointsDtos.PointsLedgerItemResponse> userLedger(
            @PathVariable long userId,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit) {
        requireOwnerOrAdmin(userId);
        return pointsService.getLedger(userId, offset, limit);
    }

    private void requireOwnerOrAdmin(long targetUserId) {
        AuthenticatedUser current = authContext.requireCurrentUser();
        if (current.userId() != targetUserId && current.role() != UserRole.ADMIN) {
            throw PointsException.forbidden("POINTS_FORBIDDEN", "Access denied to points of user: " + targetUserId);
        }
    }
}
