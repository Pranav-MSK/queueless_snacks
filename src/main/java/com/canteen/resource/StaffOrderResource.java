package com.canteen.resource;

import com.canteen.dto.OrderDetailResponse;
import com.canteen.dto.StaffOrderSummary;
import com.canteen.dto.StaffPaymentRequest;
import com.canteen.dto.StaffStatusRequest;
import com.canteen.model.Role;
import com.canteen.service.OrderService;
import com.canteen.util.SessionAuthHelper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLException;
import java.util.List;

/**
 * Staff order queue, status steps and counter payment updates.
 */
@RestController
@RequestMapping("/api/staff/orders")
public class StaffOrderResource {

    private final OrderService orderService;
    private final SessionAuthHelper sessionAuthHelper;

    public StaffOrderResource(OrderService orderService, SessionAuthHelper sessionAuthHelper) {
        this.orderService = orderService;
        this.sessionAuthHelper = sessionAuthHelper;
    }

    @GetMapping
    public ResponseEntity<List<StaffOrderSummary>> queue(@RequestParam(required = false) String date,
                                                         @RequestParam(required = false) String page,
                                                         @RequestParam(required = false) String size,
                                                         HttpServletRequest httpRequest) throws SQLException {
        HttpSession session = httpRequest.getSession(false);
        sessionAuthHelper.requireRole(session, Role.STAFF, Role.ADMIN);
        return ResponseEntity.ok(orderService.staffQueue(date, page, size));
    }

    @PutMapping("/{orderId}/status")
    public ResponseEntity<OrderDetailResponse> updateStatus(@PathVariable int orderId,
                                                            @RequestBody StaffStatusRequest request,
                                                            HttpServletRequest httpRequest) throws SQLException {
        HttpSession session = httpRequest.getSession(false);
        int staffUserId = sessionAuthHelper.requireUserId(session);
        sessionAuthHelper.requireRole(session, Role.STAFF, Role.ADMIN);
        return ResponseEntity.ok(orderService.updateOrderStatus(staffUserId, orderId, request.getStatus()));
    }

    @PutMapping("/{orderId}/payment")
    public ResponseEntity<OrderDetailResponse> updatePayment(@PathVariable int orderId,
                                                             @RequestBody StaffPaymentRequest request,
                                                             HttpServletRequest httpRequest) throws SQLException {
        HttpSession session = httpRequest.getSession(false);
        int staffUserId = sessionAuthHelper.requireUserId(session);
        sessionAuthHelper.requireRole(session, Role.STAFF, Role.ADMIN);
        return ResponseEntity.ok(orderService.markCounterPaymentPaid(staffUserId, orderId, request.getPaymentStatus()));
    }
}
