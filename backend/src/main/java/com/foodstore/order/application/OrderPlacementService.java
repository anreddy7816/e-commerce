package com.foodstore.order.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.foodstore.auth.application.UserQueryService;
import com.foodstore.auth.application.UserView;
import com.foodstore.cart.application.CartService;
import com.foodstore.catalog.application.VariantLookup.VariantInfo;
import com.foodstore.checkout.application.PriceCalculator.PricedLine;
import com.foodstore.checkout.application.QuoteService;
import com.foodstore.checkout.application.QuoteService.Item;
import com.foodstore.checkout.application.QuoteService.Priced;
import com.foodstore.checkout.application.QuoteService.QuoteRequest;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.geo.IndianState;
import com.foodstore.common.idempotency.IdempotencyService;
import com.foodstore.common.settings.StoreSettings;
import com.foodstore.common.util.Hashing;
import com.foodstore.common.util.PhoneNumbers;
import com.foodstore.customer.application.AddressService;
import com.foodstore.customer.application.AddressService.AddressView;
import com.foodstore.inventory.application.StockReservationService;
import com.foodstore.inventory.application.StockReservationService.ReserveLine;
import com.foodstore.inventory.application.StockReservationService.Shortage;
import com.foodstore.order.application.OrderViews.OrderPlaced;
import com.foodstore.order.domain.Order;
import com.foodstore.order.domain.OrderItem;
import com.foodstore.order.infra.OrderItemRepository;
import com.foodstore.order.infra.OrderRepository;
import com.foodstore.promotion.application.CouponService;
import com.foodstore.promotion.application.CouponService.CouponCheck;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code POST /orders} (docs/03 §3), all in one transaction: idempotency key, server-side pricing, FEFO stock
 * reservation with row locks, coupon use, snapshots, order number, then COD commit or an online payment window.
 */
@Service
public class OrderPlacementService {

    public static final String IDEMPOTENCY_SCOPE = "POST /orders";
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private final QuoteService quotes;
    private final StockReservationService stock;
    private final CouponService coupons;
    private final AddressService addresses;
    private final UserQueryService users;
    private final CartService carts;
    private final IdempotencyService idempotency;
    private final OrderRepository orders;
    private final OrderItemRepository orderItems;
    private final OrderSupport support;
    private final StoreSettings settings;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    public OrderPlacementService(QuoteService quotes, StockReservationService stock, CouponService coupons,
                                 AddressService addresses, UserQueryService users, CartService carts,
                                 IdempotencyService idempotency, OrderRepository orders,
                                 OrderItemRepository orderItems, OrderSupport support, StoreSettings settings,
                                 JdbcTemplate jdbc, ObjectMapper json, Clock clock) {
        this.quotes = quotes;
        this.stock = stock;
        this.coupons = coupons;
        this.addresses = addresses;
        this.users = users;
        this.carts = carts;
        this.idempotency = idempotency;
        this.orders = orders;
        this.orderItems = orderItems;
        this.support = support;
        this.settings = settings;
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    public record ShippingAddress(String fullName, String phone, String line1, String line2, String landmark,
                                  String city, String stateCode, String pincode) {
    }

    public record GuestContact(String email, String phone) {
    }

    /**
     * Signed-in customers ({@code userId} set) send a saved {@code shippingAddressId} or a typed
     * {@code shippingAddress}; guests send {@code shippingAddress} plus {@code guest} contact details.
     */
    public record PlaceOrderCommand(List<Item> items, UUID userId, UUID shippingAddressId,
                                    ShippingAddress shippingAddress, GuestContact guest, String couponCode,
                                    QuoteService.PaymentMethod paymentMethod, String customerNote) {
    }

    /** @param replayed true when an earlier response was returned for the same Idempotency-Key */
    public record PlaceResult(OrderPlaced order, boolean replayed) {
    }

    @Transactional
    public PlaceResult place(PlaceOrderCommand cmd, String idempotencyKey, String requestHash) {
        if (cmd.paymentMethod() == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Choose a payment method");
        }
        boolean guest = cmd.userId() == null;
        String guestPhone = null;
        String guestEmail = null;
        if (guest) {
            if (cmd.guest() == null || blank(cmd.guest().email()) || blank(cmd.guest().phone())) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "Enter your email and mobile number");
            }
            guestPhone = PhoneNumbers.normalize(cmd.guest().phone());
            guestEmail = cmd.guest().email().strip().toLowerCase(Locale.ROOT);
        }
        String owner = guest ? "guest:" + Hashing.sha256Hex(guestPhone + '|' + guestEmail) : "user:" + cmd.userId();

        var previous = idempotency.begin(IDEMPOTENCY_SCOPE, idempotencyKey, owner, requestHash);
        if (previous.isPresent()) {
            return new PlaceResult(replay(previous.get()), true);
        }

        // ---- destination and contact
        Order.Address ship = resolveAddress(cmd, guest);
        String contactName;
        String contactEmail;
        String contactPhone;
        if (guest) {
            contactName = ship.name();
            contactEmail = guestEmail;
            contactPhone = guestPhone;
        } else {
            UserView user = users.get(cmd.userId());
            contactName = user.fullName();
            contactEmail = user.email();
            contactPhone = user.phone() != null ? user.phone() : ship.phone();
        }

        // ---- pricing: exactly the quote logic; client totals are never used
        Priced priced = quotes.price(new QuoteRequest(cmd.items(), cmd.userId(), null, ship.stateCode(),
                ship.pincode(), cmd.couponCode(), cmd.paymentMethod(), guestPhone));
        CouponCheck coupon = priced.couponCheck();
        if (coupon != null && !coupon.applied()) {
            throw new ApiException(ErrorCode.COUPON_INVALID, coupon.message(),
                    Map.of("rejection", coupon.rejection().name()));
        }
        var r = priced.result();

        // ---- the order and its snapshots
        Instant now = clock.instant();
        boolean online = cmd.paymentMethod() == QuoteService.PaymentMethod.ONLINE;
        Instant due = online ? now.plus(Duration.ofMinutes(settings.reservationTtlMinutes())) : null;
        String guestToken = guest ? Hashing.randomToken(32) : null;
        Order order = new Order(nextOrderNumber(now), cmd.userId(), contactName, contactEmail, contactPhone,
                guestToken == null ? null : Hashing.sha256Hex(guestToken),
                online ? Order.PaymentMethod.ONLINE : Order.PaymentMethod.COD, ship,
                new Order.Amounts(r.itemsSubtotal(), r.discountTotal(), r.deliveryFee(), r.codFee(), r.taxableTotal(),
                        r.cgstTotal(), r.sgstTotal(), r.igstTotal(), r.taxTotal(), r.grandTotal()),
                coupon == null ? null : coupon.code(), priced.quote().intraState(), trim(cmd.customerNote()), now,
                due);
        orders.save(order);
        List<OrderItem> lines = new ArrayList<>();
        int lineNo = 1;
        for (PricedLine l : r.lines()) {
            VariantInfo v = priced.variants().get(l.variantId());
            lines.add(new OrderItem(order.getId(), lineNo++,
                    new OrderItem.Snapshot(v.variantId(), v.productId(), v.productName(), v.variantName(), v.sku(),
                            v.hsnCode(), v.thumbUrl(), v.mrp()),
                    new OrderItem.LineAmounts(l.unitPrice(), l.qty(), l.lineTotal(), l.discount(), l.tax().taxable(),
                            l.gstRate(), l.tax().cgst(), l.tax().sgst(), l.tax().igst(), l.netAmount())));
        }
        orderItems.saveAll(lines);
        orders.flush();

        // ---- stock (row locks, FEFO, all or nothing)
        List<Shortage> shortages = stock.reserve(order.getId(),
                lines.stream().map(l -> new ReserveLine(l.getId(), l.getVariantId(), l.getQty())).toList(), due);
        if (!shortages.isEmpty()) {
            throw new ApiException(ErrorCode.OUT_OF_STOCK, "Some items don't have enough stock",
                    Map.of("items", shortages.stream().map(s -> Map.of("variantId", s.variantId().toString(),
                            "requested", s.requested(), "available", s.available())).toList()));
        }

        // ---- coupon use (atomic counter; re-checks limits under a row lock)
        if (coupon != null) {
            coupons.reserve(coupon.couponId(), order.getId(), cmd.userId(), guestPhone, r.discountTotal());
        }

        if (online) {
            support.queueConfirmation(order, lines, guestToken, true);
        } else {
            stock.commit(order.getId());
            if (coupon != null) {
                coupons.confirm(order.getId());
            }
            support.queueConfirmation(order, lines, guestToken, false);
        }
        carts.removePurchased(cmd.userId(), lines.stream().map(OrderItem::getVariantId).toList());

        OrderPlaced placed = new OrderPlaced(order.getId(), order.getOrderNumber(), order.getStatus().name(),
                order.getPaymentMethod().name(), order.getPaymentStatus().name(), order.getGrandTotal(), online,
                order.getPaymentDueAt(), null);
        // the stored response never contains the guest token (see replay)
        idempotency.complete(IDEMPOTENCY_SCOPE, idempotencyKey, 201, placed);
        return new PlaceResult(placed.withToken(guestToken), false);
    }

    /**
     * Same key, same request: return the stored response. Guest tokens are only kept as hashes, so a guest
     * replay gets a fresh token (the previous one stops working) — the client lost the first response anyway.
     */
    private OrderPlaced replay(IdempotencyService.Stored stored) {
        OrderPlaced placed = json.convertValue(stored.body(), OrderPlaced.class);
        Order order = orders.findByIdForUpdate(placed.orderId()).orElseThrow(ApiException::notFound);
        if (order.getUserId() != null) {
            return placed;
        }
        String token = Hashing.randomToken(32);
        order.setGuestAccessTokenHash(Hashing.sha256Hex(token));
        return placed.withToken(token);
    }

    private Order.Address resolveAddress(PlaceOrderCommand cmd, boolean guest) {
        if (cmd.shippingAddressId() != null) {
            if (guest) {
                throw new ApiException(ErrorCode.UNAUTHENTICATED, "Sign in to use a saved address");
            }
            AddressView a = addresses.get(cmd.userId(), cmd.shippingAddressId());
            return new Order.Address(a.fullName(), a.phone(), a.line1(), a.line2(), a.landmark(), a.city(),
                    a.stateCode(), a.pincode());
        }
        ShippingAddress a = cmd.shippingAddress();
        if (a == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Enter a delivery address");
        }
        IndianState state = IndianState.fromCode(a.stateCode())
                .orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "Unknown state code"));
        return new Order.Address(a.fullName().strip(), PhoneNumbers.normalize(a.phone()), a.line1().strip(),
                trim(a.line2()), trim(a.landmark()), a.city().strip(), state.name(), a.pincode().strip());
    }

    /** {@code FS-2026-001001}: India-time year plus a running number from a database sequence. */
    private String nextOrderNumber(Instant now) {
        Long n = jdbc.queryForObject("SELECT nextval('order_number_seq')", Long.class);
        return "FS-" + now.atZone(INDIA).getYear() + "-" + String.format("%06d", n);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
