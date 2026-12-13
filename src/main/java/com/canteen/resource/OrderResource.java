package com.canteen.resource;

import com.canteen.dto.CheckoutRequest;
import com.canteen.dto.OrderDetailResponse;
import com.canteen.model.Role;
import com.canteen.service.OrderService;
import com.canteen.util.SessionAuthHelper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLException;
import java.util.List;

/**
 * Student checkout, order history, order details and cancellation.
 */
@RestController
@RequestMapping("/api/orders")
public class OrderResource {

    private final OrderService orderService;
    private final SessionAuthHelper sessionAuthHelper;

    public OrderResource(OrderService orderService, SessionAuthHelper sessionAuthHelper) {
        this.orderService = orderService;
        this.sessionAuthHelper = sessionAuthHelper;
    }

    @PostMapping
    public ResponseEntity<OrderDetailResponse> placeOrder(@RequestBody CheckoutRequest request,
                                                          HttpServletRequest httpRequest) throws SQLException {
        HttpSession session = httpRequest.getSession(false);
        int userId = sessionAuthHelper.requireUserId(session);
        sessionAuthHelper.requireRole(session, Role.STUDENT);
        OrderService.Placed placed = orderService.placeOrder(userId, request);
        // A repeated idempotency key returns the order that already exists.
        HttpStatus status = placed.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(placed.order());
    }

    @GetMapping("/my")
    public ResponseEntity<List<OrderDetailResponse>> myOrders(
            @RequestParam(required = false) String page,
            @RequestParam(required = false) String size,
            HttpServletRequest httpRequest) throws SQLException {
        int userId = sessionAuthHelper.requireUserId(httpRequest.getSession(false));
        return ResponseEntity.ok(orderService.listMyOrders(userId, page, size));
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<OrderDetailResponse> getOrder(@PathVariable int orderId,
                                                        HttpServletRequest httpRequest) throws SQLException {
        HttpSession session = httpRequest.getSession(false);
        int userId = sessionAuthHelper.requireUserId(session);
        Role role = sessionAuthHelper.requireRole(session, Role.STUDENT, Role.STAFF, Role.ADMIN);
        return ResponseEntity.ok(orderService.getOrderDetail(userId, role, orderId));
    }

    @PutMapping("/{orderId}/cancel")
    public ResponseEntity<OrderDetailResponse> cancelOrder(@PathVariable int orderId,
                                                           HttpServletRequest httpRequest) throws SQLException {
        HttpSession session = httpRequest.getSession(false);
        int userId = sessionAuthHelper.requireUserId(session);
        sessionAuthHelper.requireRole(session, Role.STUDENT);
        return ResponseEntity.ok(orderService.cancelOrder(userId, orderId));
    }
}
