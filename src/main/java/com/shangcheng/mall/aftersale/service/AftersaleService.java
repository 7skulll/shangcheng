package com.shangcheng.mall.aftersale.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.shangcheng.mall.aftersale.domain.AftersaleException;
import com.shangcheng.mall.aftersale.domain.AftersaleStatus;
import com.shangcheng.mall.aftersale.domain.AftersaleTicketEntity;
import com.shangcheng.mall.aftersale.domain.AftersaleType;
import com.shangcheng.mall.aftersale.domain.ReturnAcceptanceEntity;
import com.shangcheng.mall.aftersale.domain.ReturnShipmentEntity;
import com.shangcheng.mall.aftersale.mapper.AftersaleTicketMapper;
import com.shangcheng.mall.aftersale.mapper.ReturnAcceptanceMapper;
import com.shangcheng.mall.aftersale.mapper.ReturnShipmentMapper;
import com.shangcheng.mall.aftersale.port.AftersaleHold;
import com.shangcheng.mall.aftersale.port.AftersaleOrderView;
import com.shangcheng.mall.aftersale.port.RefundOutcome;
import com.shangcheng.mall.aftersale.port.TradeAftersalePort;
import com.shangcheng.mall.aftersale.web.AftersaleDtos;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AftersaleService {

    private static final DateTimeFormatter NUMBER_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS")
            .withZone(ZoneOffset.UTC);
    private static final int MAX_PAGE_SIZE = 50;

    private final AftersaleTicketMapper ticketMapper;
    private final ReturnShipmentMapper shipmentMapper;
    private final ReturnAcceptanceMapper acceptanceMapper;
    private final TradeAftersalePort tradePort;
    private final Clock clock;

    public AftersaleService(AftersaleTicketMapper ticketMapper,
                            ReturnShipmentMapper shipmentMapper,
                            ReturnAcceptanceMapper acceptanceMapper,
                            TradeAftersalePort tradePort,
                            Clock clock) {
        this.ticketMapper = ticketMapper;
        this.shipmentMapper = shipmentMapper;
        this.acceptanceMapper = acceptanceMapper;
        this.tradePort = tradePort;
        this.clock = clock;
    }

    /**
     * 买家提交售后申请。严格遵循锁顺序：先锁订单行（交易占位），再写入售后工单，任一步失败整笔回滚。
     */
    @Transactional
    public AftersaleDtos.AftersaleResponse apply(long userId, String orderNo,
                                                 AftersaleType type, String reason) {
        AftersaleOrderView view = tradePort.loadOrder(userId, orderNo);
        validateEligibility(view, type);

        String aftersaleNo = generateAftersaleNo();
        AftersaleHold hold = tradePort.hold(userId, orderNo, aftersaleNo, type);

        LocalDateTime now = now();
        AftersaleTicketEntity ticket = new AftersaleTicketEntity();
        ticket.setAftersaleNo(aftersaleNo);
        ticket.setOrderNo(orderNo);
        ticket.setUserId(userId);
        ticket.setType(type.name());
        ticket.setStatus(AftersaleStatus.REQUESTED.name());
        ticket.setReason(trimToNull(reason));
        ticket.setRefundAmount(hold.refundableAmount());
        ticket.setCurrency(hold.currency() == null ? (view.currency() == null ? "CNY" : view.currency()) : hold.currency());
        ticket.setPaymentNo(hold.paymentNo());
        ticket.setCreatedAt(now);
        ticket.setUpdatedAt(now);
        try {
            ticketMapper.insert(ticket);
        } catch (DuplicateKeyException ex) {
            throw AftersaleException.conflict("AFTERSALE_ALREADY_REQUESTED",
                    "Order already has an active aftersale request: " + orderNo);
        }
        return toResponse(requireTicket(ticket.getAftersaleNo()));
    }

    @Transactional(readOnly = true)
    public List<AftersaleDtos.AftersaleResponse> listOwn(long userId, String status,
                                                        int offset, int limit) {
        return ticketMapper.findByUserId(userId, normalizeStatus(status), normalizeOffset(offset),
                        normalizeLimit(limit))
                .stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public AftersaleDtos.AftersaleResponse getOwn(long userId, String aftersaleNo) {
        return toResponse(requireOwned(userId, aftersaleNo));
    }

    @Transactional(readOnly = true)
    public List<AftersaleDtos.AftersaleResponse> listForAdmin(String status, int offset, int limit) {
        return ticketMapper.findForAdmin(normalizeStatus(status), normalizeOffset(offset),
                        normalizeLimit(limit))
                .stream().map(this::toResponse).toList();
    }

    /**
     * 管理员审核通过。仅退款工单转待退款，退货退款工单等待买家寄回。
     */
    @Transactional
    public AftersaleDtos.AftersaleResponse approve(long reviewerId, String aftersaleNo, String note) {
        AftersaleTicketEntity ticket = requireTicket(aftersaleNo);
        AftersaleStatus status = statusOf(ticket);
        AftersaleType type = AftersaleType.valueOf(ticket.getType());
        AftersaleStatus target = type == AftersaleType.REFUND_ONLY
                ? AftersaleStatus.REFUND_PENDING
                : AftersaleStatus.RETURN_PENDING;
        if (status == target) {
            return toResponse(ticket);
        }
        if (status != AftersaleStatus.REQUESTED) {
            throw AftersaleException.conflict("AFTERSALE_STATE_CONFLICT",
                    "Aftersale " + aftersaleNo + " cannot be approved from status " + status);
        }
        LocalDateTime now = now();
        int updated = type == AftersaleType.REFUND_ONLY
                ? ticketMapper.approveToRefundPending(ticket.getId(), reviewerId, trimToNull(note), now)
                : ticketMapper.approveToReturnPending(ticket.getId(), reviewerId, trimToNull(note), now);
        if (updated != 1) {
            AftersaleTicketEntity current = requireTicket(aftersaleNo);
            if (statusOf(current) == target) {
                return toResponse(current);
            }
            throw AftersaleException.conflict("AFTERSALE_STATE_CONFLICT",
                    "Aftersale " + aftersaleNo + " changed concurrently to status " + current.getStatus());
        }
        return toResponse(requireTicket(aftersaleNo));
    }

    /**
     * 管理员拒绝。先锁订单行释放交易占位，再更新工单状态，任一步失败整笔回滚。
     */
    @Transactional
    public AftersaleDtos.AftersaleResponse reject(long reviewerId, String aftersaleNo, String note) {
        AftersaleTicketEntity ticket = requireTicket(aftersaleNo);
        AftersaleStatus status = statusOf(ticket);
        if (status == AftersaleStatus.REJECTED) {
            return toResponse(ticket);
        }
        if (status != AftersaleStatus.REQUESTED) {
            throw AftersaleException.conflict("AFTERSALE_STATE_CONFLICT",
                    "Aftersale " + aftersaleNo + " cannot be rejected from status " + status);
        }
        tradePort.release(ticket.getOrderNo(), aftersaleNo);
        int updated = ticketMapper.reject(ticket.getId(), reviewerId, trimToNull(note), now());
        if (updated != 1) {
            AftersaleTicketEntity current = requireTicket(aftersaleNo);
            if (statusOf(current) == AftersaleStatus.REJECTED) {
                return toResponse(current);
            }
            throw AftersaleException.conflict("AFTERSALE_STATE_CONFLICT",
                    "Aftersale " + aftersaleNo + " changed concurrently");
        }
        return toResponse(requireTicket(aftersaleNo));
    }

    /**
     * 买家登记退货物流。同一工单只保留一条记录，同运单重试返回原记录。
     */
    @Transactional
    public AftersaleDtos.AftersaleResponse submitReturnShipment(long userId, String aftersaleNo,
                                                                String carrier, String trackingNo) {
        AftersaleTicketEntity ticket = requireOwned(userId, aftersaleNo);
        AftersaleStatus status = statusOf(ticket);
        if (status != AftersaleStatus.RETURN_PENDING) {
            throw AftersaleException.conflict("AFTERSALE_STATE_CONFLICT",
                    "Return shipment requires RETURN_PENDING, actual " + status);
        }
        String normalizedCarrier = requireText(carrier, "carrier");
        String normalizedTracking = requireText(trackingNo, "trackingNo");

        ReturnShipmentEntity existing = shipmentMapper.findByAftersaleNo(aftersaleNo);
        if (existing != null) {
            if (sameShipment(existing, normalizedCarrier, normalizedTracking)) {
                return toResponse(ticket);
            }
            throw AftersaleException.conflict("RETURN_SHIPMENT_CONFLICT",
                    "Return shipment already registered with carrier " + existing.getCarrier()
                            + " and tracking " + existing.getTrackingNo());
        }

        LocalDateTime now = now();
        ReturnShipmentEntity shipment = new ReturnShipmentEntity();
        shipment.setAftersaleNo(aftersaleNo);
        shipment.setCarrier(normalizedCarrier);
        shipment.setTrackingNo(normalizedTracking);
        shipment.setSubmittedBy(userId);
        shipment.setSubmittedAt(now);
        shipment.setCreatedAt(now);
        shipment.setUpdatedAt(now);
        try {
            shipmentMapper.insert(shipment);
        } catch (DuplicateKeyException ex) {
            ReturnShipmentEntity raced = shipmentMapper.findByAftersaleNoForShare(aftersaleNo);
            if (raced == null) {
                throw ex;
            }
            if (!sameShipment(raced, normalizedCarrier, normalizedTracking)) {
                throw AftersaleException.conflict("RETURN_SHIPMENT_CONFLICT",
                        "Return shipment already registered concurrently for: " + aftersaleNo);
            }
        }
        return toResponse(requireTicket(aftersaleNo));
    }

    /**
     * 管理员验收退货。验收记录、工单推进与库存回补同事务，回补失败整笔回滚。
     */
    @Transactional
    public AftersaleDtos.AftersaleResponse acceptReturn(long reviewerId, String aftersaleNo, String remark) {
        AftersaleTicketEntity ticket = requireTicket(aftersaleNo);
        AftersaleStatus status = statusOf(ticket);
        if (status == AftersaleStatus.REFUND_PENDING && acceptanceMapper.findByAftersaleNo(aftersaleNo) != null) {
            return toResponse(ticket);
        }
        if (status != AftersaleStatus.RETURN_PENDING) {
            throw AftersaleException.conflict("AFTERSALE_STATE_CONFLICT",
                    "Return acceptance requires RETURN_PENDING, actual " + status);
        }
        if (shipmentMapper.findByAftersaleNo(aftersaleNo) == null) {
            throw AftersaleException.conflict("RETURN_NOT_SUBMITTED",
                    "Buyer has not registered return shipment for: " + aftersaleNo);
        }

        tradePort.restockForReturnAcceptance(ticket.getOrderNo(), aftersaleNo);

        LocalDateTime now = now();
        ReturnAcceptanceEntity acceptance = new ReturnAcceptanceEntity();
        acceptance.setAftersaleNo(aftersaleNo);
        acceptance.setAcceptedBy(reviewerId);
        acceptance.setAcceptedAt(now);
        acceptance.setRemark(trimToNull(remark));
        acceptance.setCreatedAt(now);
        acceptance.setUpdatedAt(now);
        try {
            acceptanceMapper.insert(acceptance);
        } catch (DuplicateKeyException ex) {
            acceptanceMapper.findByAftersaleNoForShare(aftersaleNo);
        }
        ticketMapper.markAccepted(ticket.getId(), reviewerId, trimToNull(remark), now);
        return toResponse(requireTicket(aftersaleNo));
    }

    /**
     * 开发与测试环境的模拟退款确认。退款结果与工单状态同事务提交，失败保留待退款状态。
     */
    // The trade service locks the order. After waiting, return the ticket committed by the winning refund.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AftersaleDtos.AftersaleResponse executeMockRefund(long operatorId, String aftersaleNo,
                                                             boolean simulateFailure, String failureReason) {
        AftersaleTicketEntity ticket = requireTicket(aftersaleNo);
        AftersaleStatus status = statusOf(ticket);
        if (status == AftersaleStatus.REFUNDED) {
            return toResponse(ticket);
        }
        if (status != AftersaleStatus.REFUND_PENDING) {
            throw AftersaleException.conflict("AFTERSALE_STATE_CONFLICT",
                    "Refund requires REFUND_PENDING, actual " + status);
        }

        RefundOutcome outcome = tradePort.executeMockRefund(ticket.getOrderNo(), aftersaleNo,
                simulateFailure, trimToNull(failureReason));
        LocalDateTime now = now();
        if (outcome.succeeded()) {
            LocalDateTime refundedAt = outcome.refundedAt() == null
                    ? now
                    : LocalDateTime.ofInstant(outcome.refundedAt(), ZoneOffset.UTC);
            ticketMapper.markRefunded(ticket.getId(), outcome.refundNo(), refundedAt, now);
        } else {
            ticketMapper.recordRefundFailure(ticket.getId(), outcome.refundNo(),
                    outcome.failureReason() == null ? "Mock refund failed" : outcome.failureReason(), now);
        }
        return toResponse(requireTicket(aftersaleNo));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requireChannelRefundPending(String orderNo, String aftersaleNo) {
        AftersaleTicketEntity ticket = lockChannelRefundTicket(orderNo, aftersaleNo);
        if (statusOf(ticket) != AftersaleStatus.REFUND_PENDING) {
            throw AftersaleException.conflict("AFTERSALE_STATE_CONFLICT",
                    "Refund requires REFUND_PENDING, actual " + ticket.getStatus());
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void confirmChannelRefund(String orderNo, String aftersaleNo, String refundNo, Instant refundedAt) {
        AftersaleTicketEntity ticket = lockChannelRefundTicket(orderNo, aftersaleNo);
        AftersaleStatus status = statusOf(ticket);
        if (status == AftersaleStatus.REFUNDED && refundNo.equals(ticket.getRefundNo())) {
            return;
        }
        LocalDateTime updatedAt = now();
        LocalDateTime confirmedAt = refundedAt == null ? updatedAt : LocalDateTime.ofInstant(refundedAt, ZoneOffset.UTC);
        if (status != AftersaleStatus.REFUND_PENDING
                || ticketMapper.markRefunded(ticket.getId(), refundNo, confirmedAt, updatedAt) != 1) {
            throw AftersaleException.conflict("AFTERSALE_STATE_CONFLICT",
                    "Could not confirm refund for aftersale " + aftersaleNo + " in status " + status);
        }
    }

    private AftersaleTicketEntity lockChannelRefundTicket(String orderNo, String aftersaleNo) {
        AftersaleTicketEntity ticket = ticketMapper.findByAftersaleNoForUpdate(aftersaleNo);
        if (ticket == null || !orderNo.equals(ticket.getOrderNo())) {
            throw AftersaleException.notFound("AFTERSALE_NOT_FOUND", "Aftersale not found: " + aftersaleNo);
        }
        return ticket;
    }

    private static void validateEligibility(AftersaleOrderView view, AftersaleType type) {
        boolean eligible = type == AftersaleType.REFUND_ONLY
                ? view.eligibleForRefundOnly()
                : view.eligibleForReturnAndRefund();
        if (eligible) {
            return;
        }
        if (AftersaleStatus.REFUNDED.name().equals(view.refundStatus())) {
            throw AftersaleException.conflict("ORDER_ALREADY_REFUNDED",
                    "Order has already been refunded: " + view.orderNo());
        }
        if (view.activeAftersaleNo() != null) {
            throw AftersaleException.conflict("AFTERSALE_ALREADY_REQUESTED",
                    "Order already has an active aftersale: " + view.activeAftersaleNo());
        }
        throw AftersaleException.conflict("AFTERSALE_NOT_ELIGIBLE",
                "Order " + view.orderNo() + " is not eligible for " + type
                        + " in status " + view.orderStatus());
    }

    private AftersaleTicketEntity requireTicket(String aftersaleNo) {
        AftersaleTicketEntity ticket = ticketMapper.findByAftersaleNo(aftersaleNo);
        if (ticket == null) {
            throw AftersaleException.notFound("AFTERSALE_NOT_FOUND",
                    "Aftersale not found: " + aftersaleNo);
        }
        return ticket;
    }

    private AftersaleTicketEntity requireOwned(long userId, String aftersaleNo) {
        AftersaleTicketEntity ticket = ticketMapper.findByAftersaleNo(aftersaleNo);
        if (ticket == null || ticket.getUserId() == null || ticket.getUserId() != userId) {
            throw AftersaleException.notFound("AFTERSALE_NOT_FOUND",
                    "Aftersale not found: " + aftersaleNo);
        }
        return ticket;
    }

    private AftersaleDtos.AftersaleResponse toResponse(AftersaleTicketEntity ticket) {
        ReturnShipmentEntity shipment = shipmentMapper.findByAftersaleNo(ticket.getAftersaleNo());
        ReturnAcceptanceEntity acceptance = acceptanceMapper.findByAftersaleNo(ticket.getAftersaleNo());
        return new AftersaleDtos.AftersaleResponse(
                ticket.getAftersaleNo(),
                ticket.getOrderNo(),
                AftersaleType.valueOf(ticket.getType()),
                ticket.getStatus(),
                ticket.getReason(),
                ticket.getRefundAmount() == null ? 0L : ticket.getRefundAmount(),
                ticket.getCurrency(),
                ticket.getRefundNo(),
                ticket.getRefundFailureReason(),
                ticket.getReviewNote(),
                toInstant(ticket.getReviewedAt()),
                toInstant(ticket.getRefundedAt()),
                toInstant(ticket.getCreatedAt()),
                toInstant(ticket.getUpdatedAt()),
                shipment == null ? null : new AftersaleDtos.ReturnShipmentView(
                        shipment.getCarrier(), shipment.getTrackingNo(), toInstant(shipment.getSubmittedAt())),
                acceptance == null ? null : toInstant(acceptance.getAcceptedAt()));
    }

    private static boolean sameShipment(ReturnShipmentEntity entity, String carrier, String trackingNo) {
        return entity.getCarrier().equalsIgnoreCase(carrier)
                && entity.getTrackingNo().equalsIgnoreCase(trackingNo);
    }

    private static AftersaleStatus statusOf(AftersaleTicketEntity ticket) {
        return AftersaleStatus.valueOf(ticket.getStatus());
    }

    private String generateAftersaleNo() {
        return "AS" + NUMBER_TIME.format(clock.instant())
                + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return AftersaleStatus.valueOf(status.trim().toUpperCase()).name();
        } catch (IllegalArgumentException ex) {
            throw AftersaleException.badRequest("INVALID_AFTERSALE_STATUS", "Unknown status: " + status);
        }
    }

    private static int normalizeOffset(int offset) {
        return Math.max(offset, 0);
    }

    private static int normalizeLimit(int limit) {
        if (limit <= 0) {
            return 20;
        }
        return Math.min(limit, MAX_PAGE_SIZE);
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw AftersaleException.badRequest("INVALID_RETURN_SHIPMENT", field + " must not be blank");
        }
        String trimmed = value.trim();
        if (trimmed.length() > 64) {
            throw AftersaleException.badRequest("INVALID_RETURN_SHIPMENT",
                    field + " must not exceed 64 characters");
        }
        return trimmed;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
