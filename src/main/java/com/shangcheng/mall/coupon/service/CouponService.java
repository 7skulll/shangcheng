package com.shangcheng.mall.coupon.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.shangcheng.mall.coupon.api.CouponTradeService;
import com.shangcheng.mall.coupon.api.LockedCouponDiscount;
import com.shangcheng.mall.coupon.domain.CampaignStatus;
import com.shangcheng.mall.coupon.domain.CouponCampaignEntity;
import com.shangcheng.mall.coupon.domain.CouponException;
import com.shangcheng.mall.coupon.domain.UserCouponEntity;
import com.shangcheng.mall.coupon.domain.UserCouponStatus;
import com.shangcheng.mall.coupon.mapper.CouponCampaignMapper;
import com.shangcheng.mall.coupon.mapper.UserCouponMapper;
import com.shangcheng.mall.coupon.web.CouponDtos;
import com.shangcheng.mall.order.domain.TradeException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CouponService implements CouponTradeService {

    private final CouponCampaignMapper campaignMapper;
    private final UserCouponMapper userCouponMapper;
    private final Clock clock;

    public CouponService(CouponCampaignMapper campaignMapper,
                         UserCouponMapper userCouponMapper,
                         Clock clock) {
        this.campaignMapper = campaignMapper;
        this.userCouponMapper = userCouponMapper;
        this.clock = clock;
    }

    @Transactional
    public CouponDtos.CampaignResponse createCampaign(CouponDtos.CreateCampaignRequest req) {
        if (!req.claimEndAt().isAfter(req.claimStartAt())) {
            throw CouponException.badRequest("INVALID_CLAIM_WINDOW", "claimEndAt must be after claimStartAt");
        }
        if (!req.validUntil().isAfter(req.validFrom())) {
            throw CouponException.badRequest("INVALID_VALID_WINDOW", "validUntil must be after validFrom");
        }
        LocalDateTime now = toUtc(clock.instant());
        CouponCampaignEntity entity = new CouponCampaignEntity();
        entity.setName(req.name());
        entity.setMinSpendFen(req.minSpendFen());
        entity.setDiscountFen(req.discountFen());
        entity.setTotalCount(req.totalCount());
        entity.setRemainingCount(req.totalCount());
        entity.setClaimStartAt(toUtc(req.claimStartAt()));
        entity.setClaimEndAt(toUtc(req.claimEndAt()));
        entity.setValidFrom(toUtc(req.validFrom()));
        entity.setValidUntil(toUtc(req.validUntil()));
        entity.setStatus(CampaignStatus.ACTIVE.name());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        campaignMapper.insert(entity);
        return toCampaignResponse(entity);
    }

    @Transactional(readOnly = true)
    public List<CouponDtos.CampaignResponse> listActiveCampaigns() {
        return campaignMapper.findActiveCampaigns(toUtc(clock.instant())).stream()
                .map(CouponService::toCampaignResponse)
                .toList();
    }

    @Transactional
    public CouponDtos.UserCouponResponse claimCoupon(long userId, long campaignId) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime nowUtc = toUtc(now);

        // Conditional UPDATE first to arbitrate concurrent claims via InnoDB row lock.
        int decremented = campaignMapper.decrementRemainingIfClaimable(campaignId, nowUtc);
        if (decremented != 1) {
            CouponCampaignEntity campaign = campaignMapper.selectById(campaignId);
            if (campaign == null) {
                throw CouponException.notFound("CAMPAIGN_NOT_FOUND", "Coupon campaign not found: " + campaignId);
            }
            if (!CampaignStatus.ACTIVE.name().equals(campaign.getStatus())) {
                throw CouponException.conflict("CAMPAIGN_INACTIVE", "Coupon campaign is not active");
            }
            if (nowUtc.isBefore(campaign.getClaimStartAt()) || nowUtc.isAfter(campaign.getClaimEndAt())) {
                throw CouponException.conflict("CAMPAIGN_OUT_OF_WINDOW", "Coupon campaign is outside claim window");
            }
            if (!campaign.getValidUntil().isAfter(nowUtc)) {
                throw CouponException.conflict("CAMPAIGN_COUPON_EXPIRED", "Coupon validity window has ended");
            }
            throw CouponException.conflict("COUPON_SOLD_OUT", "Coupon campaign has no remaining coupons");
        }

        CouponCampaignEntity campaign = campaignMapper.selectById(campaignId);
        UserCouponEntity coupon = new UserCouponEntity();
        coupon.setCampaignId(campaignId);
        coupon.setUserId(userId);
        coupon.setStatus(UserCouponStatus.AVAILABLE.name());
        coupon.setMinSpendFen(campaign.getMinSpendFen());
        coupon.setDiscountFen(campaign.getDiscountFen());
        coupon.setValidFrom(campaign.getValidFrom());
        coupon.setValidUntil(campaign.getValidUntil());
        coupon.setClaimedAt(nowUtc);
        coupon.setUpdatedAt(nowUtc);

        try {
            userCouponMapper.insert(coupon);
        } catch (DuplicateKeyException e) {
            // Rolls back the remaining_count decrement atomically in the same transaction.
            throw CouponException.conflict("COUPON_ALREADY_CLAIMED",
                    "User has already claimed a coupon for campaign: " + campaignId);
        }
        return toUserCouponResponse(coupon, now);
    }

    @Transactional(readOnly = true)
    public List<CouponDtos.UserCouponResponse> listUserCoupons(long userId) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        return userCouponMapper.findByUserIdOrderByIdDesc(userId).stream()
                .map(c -> toUserCouponResponse(c, now))
                .toList();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public LockedCouponDiscount lockForOrder(long userId, long couponId, String orderNo, long subtotalFen, Instant now) {
        LocalDateTime nowUtc = toUtc(now);
        // Conditional UPDATE first so two concurrent orders competing for one user coupon are serialized by InnoDB.
        int locked = userCouponMapper.lockIfAvailable(couponId, userId, orderNo, nowUtc);
        if (locked != 1) {
            UserCouponEntity existing = userCouponMapper.selectById(couponId);
            if (existing == null) {
                throw TradeException.notFound("COUPON_NOT_FOUND", "Coupon not found: " + couponId);
            }
            if (!existing.getUserId().equals(userId)) {
                throw TradeException.forbidden("COUPON_FORBIDDEN", "Coupon does not belong to current user");
            }
            throw TradeException.conflict("COUPON_UNAVAILABLE", "Coupon is not available for checkout: " + couponId);
        }

        UserCouponEntity coupon = userCouponMapper.selectById(couponId);
        if (subtotalFen < coupon.getMinSpendFen()) {
            throw TradeException.conflict("COUPON_THRESHOLD_NOT_MET",
                    "Order subtotal does not meet coupon minimum spend: " + coupon.getMinSpendFen());
        }
        long payAmount = subtotalFen - coupon.getDiscountFen();
        if (payAmount <= 0) {
            throw TradeException.conflict("COUPON_PAY_AMOUNT_INVALID",
                    "Payable amount after coupon discount must be greater than 0");
        }
        return new LockedCouponDiscount(coupon.getId(), coupon.getDiscountFen());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int useLockedForOrder(String orderNo, Instant now) {
        return userCouponMapper.markUsedIfLockedByOrder(orderNo, toUtc(now));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int releaseLockedForOrder(String orderNo, Instant now) {
        return userCouponMapper.releaseIfLockedByOrder(orderNo, toUtc(now));
    }

    private static CouponDtos.CampaignResponse toCampaignResponse(CouponCampaignEntity e) {
        return new CouponDtos.CampaignResponse(
                e.getId(),
                e.getName(),
                e.getMinSpendFen(),
                e.getDiscountFen(),
                e.getTotalCount(),
                e.getRemainingCount(),
                toInstant(e.getClaimStartAt()),
                toInstant(e.getClaimEndAt()),
                toInstant(e.getValidFrom()),
                toInstant(e.getValidUntil()),
                CampaignStatus.valueOf(e.getStatus()));
    }

    private static CouponDtos.UserCouponResponse toUserCouponResponse(UserCouponEntity e, Instant now) {
        UserCouponStatus status = UserCouponStatus.valueOf(e.getStatus());
        if (status == UserCouponStatus.AVAILABLE && !e.getValidUntil().toInstant(ZoneOffset.UTC).isAfter(now)) {
            status = UserCouponStatus.EXPIRED;
        }
        return new CouponDtos.UserCouponResponse(
                e.getId(),
                e.getCampaignId(),
                e.getUserId(),
                status,
                e.getMinSpendFen(),
                e.getDiscountFen(),
                toInstant(e.getValidFrom()),
                toInstant(e.getValidUntil()),
                e.getLockedOrderNo(),
                toInstant(e.getClaimedAt()),
                toInstant(e.getLockedAt()),
                toInstant(e.getUsedAt()));
    }

    private static LocalDateTime toUtc(Instant instant) {
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    private static Instant toInstant(LocalDateTime dt) {
        return dt == null ? null : dt.toInstant(ZoneOffset.UTC);
    }
}
