package com.canhlabs.funnyapp.service.payment;

import com.canhlabs.funnyapp.dto.payment.AdminOrderCheckDto;
import com.canhlabs.funnyapp.dto.payment.AdminOrderDto;
import com.canhlabs.funnyapp.dto.payment.AdminPaymentSummaryDto;
import com.canhlabs.funnyapp.dto.payment.AdminPlanDto;
import com.canhlabs.funnyapp.dto.payment.AdminTransactionDto;
import com.canhlabs.funnyapp.dto.payment.PlanRequest;
import com.canhlabs.funnyapp.enums.PaymentOrderStatus;
import com.canhlabs.funnyapp.enums.PaymentType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

/** Admin view and manual fixes for donations and Premium payments (ADR-0037, ADR-0038). */
public interface AdminPaymentService {

    /** Newest first; null filters mean "all". */
    Page<AdminOrderDto> listOrders(PaymentType type, PaymentOrderStatus status, Pageable pageable);

    /** {@link #listOrders} narrowed to orders whose code, donor name or message contains {@code q} (blank = no search). */
    Page<AdminOrderDto> listOrders(PaymentType type, PaymentOrderStatus status, String q, Pageable pageable);

    Page<AdminTransactionDto> listUnmatched(Pageable pageable);

    AdminPaymentSummaryDto summary();

    /** Attaches an UNMATCHED transfer to an order and applies the webhook amount rules. */
    AdminOrderDto linkTransaction(long transactionId, String orderCode);

    /**
     * UNMATCHED to IGNORED: a transfer no order owns (provider test send, unrelated income); it leaves the
     * unmatched list but stays stored. Calling again on an IGNORED transfer is a no-op.
     */
    void ignoreTransaction(long transactionId);

    /** UNDERPAID to RESOLVED, optionally granting Premium. Calling again on a RESOLVED order is a no-op. */
    AdminOrderDto resolveOrder(long orderId, boolean grantPremium);

    /**
     * PENDING or EXPIRED order the admin confirmed from the bank statement (no webhook arrived):
     * applies {@code amount} with the webhook amount rules, so it lands on PAID or UNDERPAID.
     */
    AdminOrderDto markPaid(long orderId, long amount);

    /**
     * Asks the order's payment provider now for transfers carrying its code (PENDING, EXPIRED or UNDERPAID) and
     * records any the webhook missed, with the webhook amount rules.
     */
    AdminOrderCheckDto checkOrderOnProvider(long orderId);

    /** PENDING or EXPIRED to CANCELLED; a later transfer with its code is then stored UNMATCHED. */
    AdminOrderDto cancelOrder(long orderId);

    List<AdminPlanDto> listPlans();

    AdminPlanDto createPlan(PlanRequest request);

    AdminPlanDto updatePlan(long id, PlanRequest request);

    AdminPlanDto setPlanActive(long id, boolean active);
}
