package com.canteen.service;

import com.canteen.dao.OrderDao;
import com.canteen.dao.OrderItemDao;
import com.canteen.dao.OrderStatusHistoryDao;
import com.canteen.dao.PaymentDao;
import com.canteen.dao.PaymentHistoryDao;
import com.canteen.dao.PickupSlotDao;
import com.canteen.dto.CheckoutRequest;
import com.canteen.dto.OrderDetailResponse;
import com.canteen.dto.OrderItemRequest;
import com.canteen.dto.StaffOrderSummary;
import com.canteen.model.FoodItem;
import com.canteen.model.Order;
import com.canteen.model.OrderItem;
import com.canteen.model.OrderStatus;
import com.canteen.model.OrderStatusHistory;
import com.canteen.model.OrderType;
import com.canteen.model.Payment;
import com.canteen.model.PaymentHistory;
import com.canteen.model.PaymentMethod;
import com.canteen.model.PaymentStatus;
import com.canteen.model.PickupSlot;
import com.canteen.model.Role;
import com.canteen.util.ApiException;
import com.canteen.util.DbConnectionUtil;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Checkout and order rules.
 *
 * A placed order and its slot reservation commit together or not at all.
 * Prices come from the database, never from the request.
 */
@Service
public class OrderService {

    private static final int MAX_QUANTITY = 20;
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int DEFAULT_STAFF_PAGE_SIZE = 50;
    private static final int MAX_STAFF_PAGE_SIZE = 200;
    private static final int MAX_ACTIVE_PER_SLOT = 2;
    /** Live orders (not cancelled, not collected) one student may hold per pickup day. */
    private static final int MAX_LIVE_PER_DAY = 2;
    /** Largest cart, in food lines. */
    private static final int MAX_CART_LINES = 20;
    /** A student cannot cancel after this time before pickup. */
    private static final Duration CANCEL_CUTOFF = Duration.ofMinutes(30);

    /** How long staff keep to close a missed pickup by hand. */
    private static final Duration NO_SHOW_GRACE = Duration.ofMinutes(2);
    private static final int NO_SHOW_BATCH = 500;

    /** The only order status steps staff may make. */
    private static final Map<OrderStatus, OrderStatus> NEXT_STATUS = Map.of(
            OrderStatus.ACCEPTED, OrderStatus.PREPARING,
            OrderStatus.PREPARING, OrderStatus.READY_FOR_PICKUP,
            OrderStatus.READY_FOR_PICKUP, OrderStatus.COLLECTED);

    /**
     * One checkout result. A repeated key returns `created = false`.
     */
    public record Placed(OrderDetailResponse order, boolean created) {}

    private final OrderDao orderDao;
    private final OrderItemDao orderItemDao;
    private final PaymentDao paymentDao;
    private final PaymentHistoryDao paymentHistoryDao;
    private final OrderStatusHistoryDao orderStatusHistoryDao;
    private final PickupSlotDao pickupSlotDao;
    private final MenuService menuService;
    private final DbConnectionUtil dbConnectionUtil;
    private final Clock clock;

    public OrderService(OrderDao orderDao,
                        OrderItemDao orderItemDao,
                        PaymentDao paymentDao,
                        PaymentHistoryDao paymentHistoryDao,
                        OrderStatusHistoryDao orderStatusHistoryDao,
                        PickupSlotDao pickupSlotDao,
                        MenuService menuService,
                        DbConnectionUtil dbConnectionUtil,
                        Clock clock) {
        this.orderDao = orderDao;
        this.orderItemDao = orderItemDao;
        this.paymentDao = paymentDao;
        this.paymentHistoryDao = paymentHistoryDao;
        this.orderStatusHistoryDao = orderStatusHistoryDao;
        this.pickupSlotDao = pickupSlotDao;
        this.menuService = menuService;
        this.dbConnectionUtil = dbConnectionUtil;
        this.clock = clock;
    }

    /**
     * Places one order for a student. Capacity is reserved inside the same
     * transaction as the order, items, payment and first history row.
     */
    public Placed placeOrder(int userId, CheckoutRequest request) throws SQLException {
        if (request == null) {
            throw ApiException.badRequest("Checkout payload is required");
        }
        String idempotencyKey = parseIdempotencyKey(request.getIdempotencyKey());
        if (idempotencyKey != null) {
            Optional<Order> earlier = orderDao.findByUserIdAndKey(userId, idempotencyKey);
            if (earlier.isPresent()) {
                return new Placed(assemble(earlier.get()), false);
            }
        }
        OrderType orderType = parseOrderType(request.getOrderType());
        PaymentMethod paymentMethod = parsePaymentMethod(request.getPaymentMethod());
        PickupSlot slot = loadSlot(request.getSlotId());
        checkSlotTime(orderType, slot);
        List<OrderItem> items = buildItems(request.getItems());
        BigDecimal total = totalOf(items);

        if (paymentMethod == PaymentMethod.ONLINE && !Boolean.TRUE.equals(request.getSimulatePaymentSuccess())) {
            throw ApiException.paymentRequired("Payment failed. No order was placed.");
        }

        Order order = new Order();
        order.setUserId(userId);
        order.setSlotId(slot.getSlotId());
        order.setOrderType(orderType);
        order.setTotalAmount(total);
        order.setOrderStatus(OrderStatus.ACCEPTED);
        order.setIdempotencyKey(idempotencyKey);

        try (Connection conn = dbConnectionUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (!pickupSlotDao.incrementBookedCount(conn, slot.getSlotId())) {
                    throw ApiException.conflict("Pickup slot is full");
                }
                // The slot row is now locked, so this count sees the orders of
                // every other checkout that just finished in this slot.
                if (orderDao.countActiveForStudentInSlot(conn, userId, slot.getSlotId()) >= MAX_ACTIVE_PER_SLOT) {
                    throw ApiException.conflict("You already hold " + MAX_ACTIVE_PER_SLOT
                            + " places in this slot");
                }
                if (orderDao.countLiveForStudentOnDate(conn, userId, slot.getSlotDate()) >= MAX_LIVE_PER_DAY) {
                    throw ApiException.conflict("You already hold " + MAX_LIVE_PER_DAY
                            + " live orders for " + slot.getSlotDate());
                }
                orderDao.create(conn, order);
                for (OrderItem item : items) {
                    item.setOrderId(order.getOrderId());
                }
                orderItemDao.createBatch(conn, items);
                Payment payment = buildPayment(order, paymentMethod);
                paymentDao.create(conn, payment);
                paymentHistoryDao.create(conn, buildPaymentHistory(order.getOrderId(), null,
                        payment.getPaymentStatus(), userId));
                orderStatusHistoryDao.create(conn, buildHistory(order.getOrderId(), null, OrderStatus.ACCEPTED, userId));
                // Build the reply before the commit, on this connection. A failed
                // read then rolls the order back too, so the student never sees
                // an error for an order that was saved.
                OrderDetailResponse detail = assemble(conn, order);
                conn.commit();
                return new Placed(detail, true);
            } catch (SQLException ex) {
                conn.rollback();
                // A second request with the same key can pass the first check
                // and then lose the insert race. The unique index rejects it
                // here, so answer with the order the winner made.
                Placed replay = findReplay(userId, idempotencyKey);
                if (replay != null) {
                    return replay;
                }
                throw ex;
            } catch (RuntimeException ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    private Placed findReplay(int userId, String idempotencyKey) throws SQLException {
        if (idempotencyKey == null) {
            return null;
        }
        Optional<Order> earlier = orderDao.findByUserIdAndKey(userId, idempotencyKey);
        return earlier.isPresent() ? new Placed(assemble(earlier.get()), false) : null;
    }

    private String parseIdempotencyKey(String value) {
        if (value == null) {
            return null;
        }
        String key = value.trim();
        if (key.isEmpty()) {
            return null;
        }
        if (key.length() > 64) {
            throw ApiException.badRequest("idempotencyKey must be 64 characters or less");
        }
        return key;
    }

    public List<OrderDetailResponse> listMyOrders(int userId, String pageParam, String sizeParam)
            throws SQLException {
        int page = parsePage(pageParam);
        int size = parseSize(sizeParam, DEFAULT_PAGE_SIZE, MAX_PAGE_SIZE);
        List<OrderDetailResponse> result = new ArrayList<>();
        for (Order order : orderDao.findByUserId(userId, size, offset(page, size))) {
            result.add(assemble(order));
        }
        return result;
    }

    /**
     * Reads one order. The owner sees it, and so do STAFF and ADMIN.
     */
    public OrderDetailResponse getOrderDetail(int requesterId, Role requesterRole, int orderId) throws SQLException {
        Order order = orderDao.findById(orderId)
                .orElseThrow(() -> ApiException.notFound("Order not found"));
        if (order.getUserId() != requesterId && requesterRole != Role.STAFF && requesterRole != Role.ADMIN) {
            throw ApiException.notFound("Order not found");
        }
        return assemble(order);
    }

    /**
     * Cancels an ACCEPTED order. The row lock stops two cancellations from
     * releasing the same place twice.
     */
    public OrderDetailResponse cancelOrder(int userId, int orderId) throws SQLException {
        try (Connection conn = dbConnectionUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Order order = orderDao.findByIdForUpdate(conn, orderId)
                        .orElseThrow(() -> ApiException.notFound("Order not found"));
                if (order.getUserId() != userId) {
                    throw ApiException.notFound("Order not found");
                }
                if (order.getOrderStatus() != OrderStatus.ACCEPTED) {
                    throw ApiException.conflict("Only accepted orders can be cancelled");
                }
                PickupSlot slot = pickupSlotDao.findById(conn, order.getSlotId()).orElse(null);
                if (slot != null) {
                    LocalDateTime pickup = LocalDateTime.of(slot.getSlotDate(), slot.getStartTime());
                    if (!LocalDateTime.now(clock).plus(CANCEL_CUTOFF).isBefore(pickup)) {
                        throw ApiException.conflict("Orders cannot be cancelled within 30 minutes of pickup");
                    }
                }
                orderDao.updateStatus(conn, orderId, OrderStatus.CANCELLED);
                order.setOrderStatus(OrderStatus.CANCELLED);
                if (paymentDao.markRefunded(conn, orderId, Instant.now(clock))) {
                    paymentHistoryDao.create(conn, buildPaymentHistory(orderId,
                            PaymentStatus.PAID, PaymentStatus.REFUNDED, userId));
                }
                pickupSlotDao.decrementBookedCount(conn, order.getSlotId());
                orderStatusHistoryDao.create(conn,
                        buildHistory(orderId, OrderStatus.ACCEPTED, OrderStatus.CANCELLED, userId));
                OrderDetailResponse detail = assemble(conn, order);
                conn.commit();
                return detail;
            } catch (RuntimeException | SQLException ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    /**
     * Staff queue for one pickup date. A missing date means today.
     * The list holds every order for that date, cancelled ones included.
     */
    public List<StaffOrderSummary> staffQueue(String dateParam, String pageParam, String sizeParam)
            throws SQLException {
        LocalDate date = LocalDate.now(clock);
        if (dateParam != null && !dateParam.trim().isEmpty()) {
            try {
                date = LocalDate.parse(dateParam.trim());
            } catch (DateTimeParseException ex) {
                throw ApiException.badRequest("date must be YYYY-MM-DD");
            }
        }
        int page = parsePage(pageParam);
        int size = parseSize(sizeParam, DEFAULT_STAFF_PAGE_SIZE, MAX_STAFF_PAGE_SIZE);
        return orderDao.findStaffQueue(date, size, offset(page, size));
    }

    /** Page numbers start at 1. */
    private int parsePage(String value) {
        if (value == null || value.trim().isEmpty()) {
            return 1;
        }
        try {
            int page = Integer.parseInt(value.trim());
            if (page >= 1) {
                return page;
            }
        } catch (NumberFormatException ignored) {
            // Falls through to the same error.
        }
        throw ApiException.badRequest("page must be a whole number of 1 or more");
    }

    private int parseSize(String value, int defaultValue, int max) {
        if (value == null || value.trim().isEmpty()) {
            return defaultValue;
        }
        try {
            int size = Integer.parseInt(value.trim());
            if (size >= 1 && size <= max) {
                return size;
            }
        } catch (NumberFormatException ignored) {
            // Falls through to the same error.
        }
        throw ApiException.badRequest("size must be a whole number from 1 to " + max);
    }

    private long offset(int page, int size) {
        return (long) (page - 1) * size;
    }

    /**
     * Moves an order one step: ACCEPTED, PREPARING, READY_FOR_PICKUP, COLLECTED.
     * NO_SHOW closes an open order after its pickup slot ends.
     * The row lock stops two staff clicks from writing two history rows.
     */
    public OrderDetailResponse updateOrderStatus(int staffUserId, int orderId, String status) throws SQLException {
        OrderStatus target = parseStaffStatus(status);
        try (Connection conn = dbConnectionUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Order order = orderDao.findByIdForUpdate(conn, orderId)
                        .orElseThrow(() -> ApiException.notFound("Order not found"));
                OrderStatus current = order.getOrderStatus();
                if (target == OrderStatus.NO_SHOW) {
                    requireNoShowAllowed(order);
                } else if (NEXT_STATUS.get(current) != target) {
                    throw ApiException.conflict("Cannot move an order from " + current + " to " + target);
                }
                if (target == OrderStatus.COLLECTED) {
                    requirePaidPayment(conn, orderId);
                }
                orderDao.updateStatus(conn, orderId, target);
                order.setOrderStatus(target);
                orderStatusHistoryDao.create(conn, buildHistory(orderId, current, target, staffUserId));
                OrderDetailResponse detail = assemble(conn, order);
                conn.commit();
                return detail;
            } catch (RuntimeException | SQLException ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }
    public OrderDetailResponse markCounterPaymentPaid(int staffUserId, int orderId, String paymentStatus)
            throws SQLException {
        if (paymentStatus == null || paymentStatus.trim().isEmpty()) {
            throw ApiException.badRequest("paymentStatus is required");
        }
        if (!"PAID".equalsIgnoreCase(paymentStatus.trim())) {
            throw ApiException.badRequest("paymentStatus must be PAID");
        }
        try (Connection conn = dbConnectionUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Order order = orderDao.findByIdForUpdate(conn, orderId)
                        .orElseThrow(() -> ApiException.notFound("Order not found"));
                if (order.getOrderStatus() == OrderStatus.CANCELLED) {
                    throw ApiException.conflict("A cancelled order cannot take a payment");
                }
                if (!paymentDao.markPaid(conn, orderId, null, Instant.now(clock), staffUserId)) {
                    throw ApiException.conflict("Only a PENDING counter payment can be marked PAID");
                }
                paymentHistoryDao.create(conn, buildPaymentHistory(orderId,
                        PaymentStatus.PENDING, PaymentStatus.PAID, staffUserId));
                OrderDetailResponse detail = assemble(conn, order);
                conn.commit();
                return detail;
            } catch (RuntimeException | SQLException ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    /**
     * A no-show closes an order the student did not collect. It needs an open
     * order and a pickup slot that has ended. The slot place stays booked,
     * because a past slot cannot be booked again. No money moves: a paid
     * payment stays paid.
     */
    private void requireNoShowAllowed(Order order) throws SQLException {
        OrderStatus current = order.getOrderStatus();
        if (!isOpenStatus(current)) {
            throw ApiException.conflict("Cannot move an order from " + current + " to NO_SHOW");
        }
        PickupSlot slot = pickupSlotDao.findById(order.getSlotId())
                .orElseThrow(() -> ApiException.conflict("The order has no pickup slot"));
        LocalDateTime slotEnd = LocalDateTime.of(slot.getSlotDate(), slot.getEndTime());
        if (LocalDateTime.now(clock).isBefore(slotEnd)) {
            throw ApiException.conflict("A no-show can be set only after the pickup slot ends");
        }
    }

    private static boolean isOpenStatus(OrderStatus status) {
        return status == OrderStatus.ACCEPTED || status == OrderStatus.PREPARING
                || status == OrderStatus.READY_FOR_PICKUP;
    }

    /**
     * Closes abandoned pickups. An open order whose slot ended more than
     * {@link #NO_SHOW_GRACE} ago becomes NO_SHOW. The grace lets staff still
     * set the step right after the slot ends. Returns how many it closed.
     */
    public int closeMissedPickups() throws SQLException {
        LocalDateTime cutoff = LocalDateTime.now(clock).minus(NO_SHOW_GRACE);
        int closed = 0;
        for (int orderId : orderDao.findOverdueOpenOrderIds(cutoff, NO_SHOW_BATCH)) {
            if (closeMissedPickup(orderId)) {
                closed++;
            }
        }
        return closed;
    }

    /**
     * Closes one order. The row lock and the status re-check stop a staff
     * click and this pass from writing two history rows.
     */
    private boolean closeMissedPickup(int orderId) throws SQLException {
        try (Connection conn = dbConnectionUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Optional<Order> found = orderDao.findByIdForUpdate(conn, orderId);
                if (found.isEmpty() || !isOpenStatus(found.get().getOrderStatus())) {
                    conn.rollback();
                    return false;
                }
                OrderStatus current = found.get().getOrderStatus();
                orderDao.updateStatus(conn, orderId, OrderStatus.NO_SHOW);
                orderStatusHistoryDao.create(conn,
                        buildHistory(orderId, current, OrderStatus.NO_SHOW, null));
                conn.commit();
                return true;
            } catch (RuntimeException | SQLException ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    /**
     * Stops unpaid food from leaving the counter. The check runs under the
     * order row lock, so a payment cannot slip in between.
     */
    private void requirePaidPayment(Connection conn, int orderId) throws SQLException {
        PaymentStatus status = paymentDao.findStatusByOrderId(conn, orderId)
                .orElseThrow(() -> ApiException.conflict("The order has no payment"));
        if (status != PaymentStatus.PAID) {
            throw ApiException.conflict("Collect the payment before the food (payment is " + status + ")");
        }
    }

    private OrderStatus parseStaffStatus(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw ApiException.badRequest("status is required");
        }
        try {
            return OrderStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("status must be PREPARING, READY_FOR_PICKUP, COLLECTED or NO_SHOW");
        }
    }

    private OrderDetailResponse assemble(Connection conn, Order order) throws SQLException {
        OrderDetailResponse response = new OrderDetailResponse();
        response.setOrder(order);
        response.setSlot(pickupSlotDao.findById(conn, order.getSlotId()).orElse(null));
        response.setItems(orderItemDao.findByOrderId(conn, order.getOrderId()));
        response.setPayment(paymentDao.findByOrderId(conn, order.getOrderId()).orElse(null));
        response.setStatusHistory(orderStatusHistoryDao.findByOrderId(conn, order.getOrderId()));
        response.setPaymentHistory(paymentHistoryDao.findByOrderId(conn, order.getOrderId()));
        return response;
    }

    private OrderDetailResponse assemble(Order order) throws SQLException {
        OrderDetailResponse response = new OrderDetailResponse();
        response.setOrder(order);
        response.setSlot(pickupSlotDao.findById(order.getSlotId()).orElse(null));
        response.setItems(orderItemDao.findByOrderId(order.getOrderId()));
        response.setPayment(paymentDao.findByOrderId(order.getOrderId()).orElse(null));
        response.setStatusHistory(orderStatusHistoryDao.findByOrderId(order.getOrderId()));
        response.setPaymentHistory(paymentHistoryDao.findByOrderId(order.getOrderId()));
        return response;
    }

    private Payment buildPayment(Order order, PaymentMethod method) {
        Payment payment = new Payment();
        payment.setOrderId(order.getOrderId());
        payment.setPaymentMethod(method);
        payment.setAmount(order.getTotalAmount());
        if (method == PaymentMethod.ONLINE) {
            payment.setPaymentStatus(PaymentStatus.PAID);
            payment.setTransactionRef("SIM-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(Locale.ROOT));
            payment.setPaymentDate(Instant.now(clock));
        } else {
            payment.setPaymentStatus(PaymentStatus.PENDING);
        }
        return payment;
    }

    private OrderStatusHistory buildHistory(int orderId, OrderStatus oldStatus, OrderStatus newStatus,
                                            Integer changedBy) {
        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrderId(orderId);
        history.setOldStatus(oldStatus == null ? null : oldStatus.name());
        history.setNewStatus(newStatus.name());
        history.setChangedBy(changedBy);
        return history;
    }

    private PaymentHistory buildPaymentHistory(int orderId, PaymentStatus oldStatus, PaymentStatus newStatus,
                                               Integer changedBy) {
        PaymentHistory history = new PaymentHistory();
        history.setOrderId(orderId);
        history.setOldStatus(oldStatus == null ? null : oldStatus.name());
        history.setNewStatus(newStatus.name());
        history.setChangedBy(changedBy);
        return history;
    }

    private PickupSlot loadSlot(Integer slotId) throws SQLException {
        if (slotId == null || slotId <= 0) {
            throw ApiException.badRequest("Valid slotId is required");
        }
        return pickupSlotDao.findById(slotId)
                .orElseThrow(() -> ApiException.notFound("Pickup slot not found"));
    }

    /**
     * Instant orders use today's slot and may start now. Scheduled orders need
     * at least 30 minutes of notice. Both must not be in the past.
     */
    private void checkSlotTime(OrderType orderType, PickupSlot slot) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime start = LocalDateTime.of(slot.getSlotDate(), slot.getStartTime());
        if (start.isBefore(now)) {
            throw ApiException.badRequest("Pickup slot is in the past");
        }
        if (orderType == OrderType.INSTANT) {
            if (!slot.getSlotDate().equals(now.toLocalDate())) {
                throw ApiException.badRequest("Instant orders must use today's pickup slot");
            }
            return;
        }
        if (start.isBefore(now.plus(SlotService.MIN_NOTICE))) {
            throw ApiException.badRequest("Scheduled orders need at least 30 minutes notice");
        }
    }

    private List<OrderItem> buildItems(List<OrderItemRequest> requests) throws SQLException {
        if (requests == null || requests.isEmpty()) {
            throw ApiException.badRequest("Cart must contain at least one item");
        }
        if (requests.size() > MAX_CART_LINES) {
            throw ApiException.badRequest("Cart can contain at most " + MAX_CART_LINES + " items");
        }
        Set<Integer> seen = new HashSet<>();
        List<OrderItem> items = new ArrayList<>();
        for (OrderItemRequest request : requests) {
            if (request == null || request.getFoodId() == null || request.getFoodId() <= 0) {
                throw ApiException.badRequest("Valid foodId is required for every item");
            }
            int foodId = request.getFoodId();
            if (!seen.add(foodId)) {
                throw ApiException.badRequest("Duplicate food item in cart: " + foodId);
            }
            Integer quantity = request.getQuantity();
            if (quantity == null || quantity < 1 || quantity > MAX_QUANTITY) {
                throw ApiException.badRequest("Quantity must be between 1 and " + MAX_QUANTITY);
            }
            FoodItem food = menuService.getFood(foodId);
            if (!food.isActive() || !food.isAvailability() || !menuService.isCategoryActive(food.getCategoryId())) {
                throw ApiException.conflict("Food item is not available: " + food.getFoodName());
            }
            BigDecimal unitPrice = food.getPrice().setScale(2, RoundingMode.HALF_UP);
            OrderItem item = new OrderItem();
            item.setFoodId(foodId);
            item.setFoodNameSnapshot(food.getFoodName());
            item.setQuantity(quantity);
            item.setUnitPrice(unitPrice);
            item.setSubtotal(unitPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP));
            items.add(item);
        }
        return items;
    }

    private BigDecimal totalOf(List<OrderItem> items) {
        BigDecimal total = BigDecimal.ZERO;
        for (OrderItem item : items) {
            total = total.add(item.getSubtotal());
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    private OrderType parseOrderType(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw ApiException.badRequest("Order type is required");
        }
        try {
            return OrderType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("Order type must be INSTANT or SCHEDULED");
        }
    }

    private PaymentMethod parsePaymentMethod(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw ApiException.badRequest("Payment method is required");
        }
        try {
            return PaymentMethod.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("Payment method must be ONLINE or COUNTER");
        }
    }
}
