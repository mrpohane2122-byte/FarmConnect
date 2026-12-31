import { lazy, Suspense, useEffect, useRef, useState } from "react";
import { useDispatch } from "react-redux";
import { ArrowRight, MapPin, Minus, Plus, ShoppingBasket, Sprout, X } from "lucide-react";
import { Link } from "react-router-dom";
import { ordersApi } from "../api/client.js";
import { clearCart, removeFromCart, updateQuantity } from "../store/cartSlice.js";
import { toCoordinates } from "../utils/location.js";
const CoordinatePicker = lazy(() => import("./CoordinatePicker.jsx"));

function getFocusableElements(container) {
  if (!container) return [];
  return Array.from(
    container.querySelectorAll(
      'a[href], button:not([disabled]), textarea:not([disabled]), input:not([disabled]), select:not([disabled]), [tabindex]:not([tabindex="-1"])',
    ),
  ).filter((element) => {
    const style = window.getComputedStyle(element);
    return style.visibility !== "hidden" && style.display !== "none" && element.getClientRects().length > 0;
  });
}

export default function CartDrawer({ open, onClose, items, location, onLocationOpen, onOrderPlaced, basketDelivery, deliveryPin, onDeliveryPinChange }) {
  const dispatch = useDispatch();
  const [checkoutMessage, setCheckoutMessage] = useState("");
  const [deliveryAddress, setDeliveryAddress] = useState("");
  const [deliveryMode, setDeliveryMode] = useState("ASAP");
  const [scheduledDeliveryDate, setScheduledDeliveryDate] = useState(() => localDateValue(new Date()));
  const [deliveryTimeSlot, setDeliveryTimeSlot] = useState("MORNING");
  const [submitting, setSubmitting] = useState(false);
  const drawerRef = useRef(null);
  const closeButtonRef = useRef(null);
  const previouslyFocusedRef = useRef(null);
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;

  const subtotal = items.reduce((sum, item) => sum + item.price * item.quantity, 0);
  const isConsumerSignedIn = localStorage.getItem("farmconnect-role") === "CONSUMER" && Boolean(localStorage.getItem("farmconnect-token"));
  const deliveryPoint = toCoordinates(deliveryPin.latitude, deliveryPin.longitude);
  const { undeliverableItems, checking } = basketDelivery;
  const undeliverableIds = new Set(undeliverableItems.map((item) => item.id));
  const maxDeliveryDate = new Date();
  maxDeliveryDate.setDate(maxDeliveryDate.getDate() + 30);

  // Lock background page scroll while the drawer is open and preserve scroll position.
  useEffect(() => {
    if (!open) return undefined;

    const { body, documentElement } = document;
    const scrollY = window.scrollY || documentElement.scrollTop || 0;
    const scrollbarWidth = Math.max(0, window.innerWidth - documentElement.clientWidth);

    const prevBodyStyle = {
      position: body.style.position,
      top: body.style.top,
      left: body.style.left,
      right: body.style.right,
      width: body.style.width,
      overflow: body.style.overflow,
      paddingRight: body.style.paddingRight,
      overscrollBehavior: body.style.overscrollBehavior,
    };
    const prevHtmlStyle = {
      overflow: documentElement.style.overflow,
      overscrollBehavior: documentElement.style.overscrollBehavior,
      scrollBehavior: documentElement.style.scrollBehavior,
    };

    documentElement.style.overflow = "hidden";
    documentElement.style.overscrollBehavior = "none";
    body.style.position = "fixed";
    body.style.top = `-${scrollY}px`;
    body.style.left = "0";
    body.style.right = "0";
    body.style.width = "100%";
    body.style.overflow = "hidden";
    body.style.overscrollBehavior = "none";
    if (scrollbarWidth > 0) {
      const currentPaddingRight = Number.parseFloat(window.getComputedStyle(body).paddingRight) || 0;
      body.style.paddingRight = `${currentPaddingRight + scrollbarWidth}px`;
    }

    return () => {
      documentElement.style.overflow = prevHtmlStyle.overflow;
      documentElement.style.overscrollBehavior = prevHtmlStyle.overscrollBehavior;
      documentElement.style.scrollBehavior = "auto";

      body.style.position = prevBodyStyle.position;
      body.style.top = prevBodyStyle.top;
      body.style.left = prevBodyStyle.left;
      body.style.right = prevBodyStyle.right;
      body.style.width = prevBodyStyle.width;
      body.style.overflow = prevBodyStyle.overflow;
      body.style.paddingRight = prevBodyStyle.paddingRight;
      body.style.overscrollBehavior = prevBodyStyle.overscrollBehavior;

      window.scrollTo(0, scrollY);
      window.requestAnimationFrame(() => {
        documentElement.style.scrollBehavior = prevHtmlStyle.scrollBehavior;
      });
    };
  }, [open]);

  // Manage keyboard focus, focus trap, and Escape to close.
  useEffect(() => {
    if (!open) return undefined;

    previouslyFocusedRef.current = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const focusFrame = window.requestAnimationFrame(() => {
      (closeButtonRef.current || drawerRef.current)?.focus({ preventScroll: true });
    });

    const handleKeyDown = (event) => {
      if (event.key === "Escape") {
        event.preventDefault();
        onCloseRef.current();
        return;
      }
      if (event.key !== "Tab" || !drawerRef.current) return;

      const focusable = getFocusableElements(drawerRef.current);
      if (focusable.length === 0) {
        event.preventDefault();
        drawerRef.current.focus();
        return;
      }

      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      const active = document.activeElement;
      if (event.shiftKey) {
        if (active === first || active === drawerRef.current || !drawerRef.current.contains(active)) {
          event.preventDefault();
          last.focus();
        }
      } else if (active === last || !drawerRef.current.contains(active)) {
        event.preventDefault();
        first.focus();
      }
    };

    document.addEventListener("keydown", handleKeyDown);
    return () => {
      window.cancelAnimationFrame(focusFrame);
      document.removeEventListener("keydown", handleKeyDown);
      const restoreTarget = previouslyFocusedRef.current;
      if (restoreTarget && document.contains(restoreTarget)) {
        restoreTarget.focus({ preventScroll: true });
      }
    };
  }, [open]);

  if (!open) return null;

  const placeOrder = async () => {
    setCheckoutMessage("");
    if (localStorage.getItem("farmconnect-role") !== "CONSUMER" || !localStorage.getItem("farmconnect-token")) {
      setCheckoutMessage("Sign in with a consumer account to place your order.");
      return;
    }
    if (!deliveryAddress.trim()) {
      setCheckoutMessage("Enter a delivery address to continue.");
      return;
    }
    if (!deliveryPoint) {
      setCheckoutMessage("Choose the delivery point on the map so your rider can find you.");
      return;
    }
    if (undeliverableItems.length > 0) {
      setCheckoutMessage("Some items can’t be delivered to this point. Remove them or choose another delivery point.");
      return;
    }
    if (deliveryMode === "SCHEDULED" && (!scheduledDeliveryDate || !deliveryTimeSlot)) {
      setCheckoutMessage("Choose a delivery date and time slot to continue.");
      return;
    }
    setSubmitting(true);
    try {
      const { data } = await ordersApi.place({
        deliveryAddress: deliveryAddress.trim(),
        scheduledDeliveryDate: deliveryMode === "SCHEDULED" ? scheduledDeliveryDate : null,
        deliveryTimeSlot: deliveryMode === "SCHEDULED" ? deliveryTimeSlot : null,
        items: items.map((item) => ({ productId: item.id, quantity: item.quantity })),
        deliveryLatitude: deliveryPoint.latitude,
        deliveryLongitude: deliveryPoint.longitude,
      });
      dispatch(clearCart());
      setDeliveryAddress("");
      setDeliveryMode("ASAP");
      setScheduledDeliveryDate(localDateValue(new Date()));
      setDeliveryTimeSlot("MORNING");
      const timeLabel = { ASAP: "as soon as possible", MORNING: "8:00–11:00", MIDDAY: "11:00–14:00", AFTERNOON: "14:00–17:00", EVENING: "17:00–20:00" }[data.deliveryTimeSlot];
      setCheckoutMessage(`Order placed! Your order ID is ${data.id}. Delivery is ${data.deliveryTimeSlot === "ASAP" ? timeLabel : `scheduled for ${data.scheduledDeliveryDate} (${timeLabel})`}. Payment is cash on delivery.`);
      await onOrderPlaced?.();
    } catch (error) {
      setCheckoutMessage(error.response?.data?.message || "We couldn’t place your order. Please try again.");
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div
      className="drawer-backdrop"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <aside
        ref={drawerRef}
        className="cart-drawer"
        role="dialog"
        aria-modal="true"
        aria-labelledby="cart-drawer-title"
        tabIndex={-1}
      >
        <div className="drawer-header">
          <div>
            <p className="eyebrow">YOUR BASKET</p>
            <h2 id="cart-drawer-title">Good things, gathered.</h2>
          </div>
          <button
            ref={closeButtonRef}
            type="button"
            className="icon-button drawer-close-button"
            onClick={onClose}
            aria-label="Close basket"
          >
            <X size={19} />
          </button>
        </div>
        {items.length === 0 ? (
          <div className="empty-cart">
            <span className="empty-cart-icon"><ShoppingBasket size={27} /></span>
            <h3>{checkoutMessage ? "Thank you for shopping local." : "Your basket is taking a breather."}</h3>
            {checkoutMessage ? <p className="checkout-note" role="status">{checkoutMessage}</p> : <p>Find something fresh from a farm near you.</p>}
            <button type="button" className="button button-dark" onClick={onClose}>Explore the harvest <ArrowRight size={16} /></button>
          </div>
        ) : (
          <>
            <div className="drawer-body">
              <div className="cart-items" aria-label="Items in your basket">
                {items.map((item) => {
                  const stockQuantity = Number(item.stockQuantity);
                  const hasStock = Number.isFinite(stockQuantity);
                  const atMaxStock = hasStock && item.quantity >= stockQuantity;
                  return (
                    <div className={`cart-item${undeliverableIds.has(item.id) ? " cart-item-undeliverable" : ""}`} key={item.id}>
                      {item.image
                        ? <img src={item.image} alt={item.imageAlt || item.name} />
                        : <span className="cart-item-placeholder" aria-hidden="true"><Sprout size={22} /></span>}
                      <div className="cart-item-detail">
                        <strong className="cart-item-name">{item.name}</strong>
                        {item.farm && <span className="cart-item-farm">{item.farm}</span>}
                        <span className="cart-item-unit-price">₹{item.price} / {item.unit}</span>
                        {hasStock && (
                          <small className="cart-item-stock">
                            {stockQuantity <= 0 ? "Out of stock" : `${stockQuantity} ${item.unit} available`}
                          </small>
                        )}
                        {undeliverableIds.has(item.id) && (
                          <small className="cart-item-warning">Can’t be delivered to your delivery point</small>
                        )}
                        <div className="quantity-control" role="group" aria-label={`Quantity for ${item.name}`}>
                          <button
                            type="button"
                            onClick={() => dispatch(updateQuantity({ id: item.id, quantity: item.quantity - 1 }))}
                            aria-label={`Decrease quantity of ${item.name}`}
                          >
                            <Minus size={13} />
                          </button>
                          <span aria-live="polite">{item.quantity}</span>
                          <button
                            type="button"
                            onClick={() => dispatch(updateQuantity({ id: item.id, quantity: item.quantity + 1 }))}
                            aria-label={`Increase quantity of ${item.name}`}
                            disabled={atMaxStock}
                          >
                            <Plus size={13} />
                          </button>
                        </div>
                      </div>
                      <div className="cart-item-end">
                        <strong>₹{item.price * item.quantity}</strong>
                        <button
                          type="button"
                          className="text-button"
                          onClick={() => dispatch(removeFromCart(item.id))}
                          aria-label={`Remove ${item.name} from basket`}
                        >
                          Remove
                        </button>
                      </div>
                    </div>
                  );
                })}
              </div>

              <div className="checkout-box">
                <p className="checkout-section-title">Delivery details</p>
                {undeliverableItems.length > 0 && (
                  <p className="checkout-note checkout-warning" role="alert">
                    {undeliverableItems.length === 1 ? "1 item" : `${undeliverableItems.length} items`} in your basket can’t be delivered to this point. Your basket is unchanged — remove {undeliverableItems.length === 1 ? "it" : "them"} or choose another delivery point.
                  </p>
                )}
                <p className="checkout-location">
                  <MapPin size={13} aria-hidden="true" />
                  <span>{location ? `Shopping for ${location.fullAddress}` : "No delivery location selected"}</span>
                  <button type="button" className="text-button" onClick={onLocationOpen}>{location ? "Change" : "Choose"}</button>
                </p>
                <label className="checkout-address">
                  <span>Delivery address</span>
                  <textarea
                    value={deliveryAddress}
                    onChange={(event) => setDeliveryAddress(event.target.value)}
                    maxLength="1000"
                    placeholder="House, street, city, pincode"
                  />
                </label>
                <Suspense fallback={<p className="checkout-note">Loading map…</p>}>
                  <CoordinatePicker
                    label="Pin your delivery location"
                    latitude={deliveryPin.latitude}
                    longitude={deliveryPin.longitude}
                    onChange={(latitude, longitude) => {
                      setCheckoutMessage("");
                      onDeliveryPinChange({ latitude, longitude });
                    }}
                  />
                </Suspense>
                <label className="checkout-address">
                  <span>Delivery timing</span>
                  <select value={deliveryMode} onChange={(event) => setDeliveryMode(event.target.value)}>
                    <option value="ASAP">As soon as possible</option>
                    <option value="SCHEDULED">Schedule delivery</option>
                  </select>
                </label>
                {deliveryMode === "SCHEDULED" && (
                  <div className="checkout-schedule-grid">
                    <label className="checkout-address">
                      <span>Delivery date</span>
                      <input
                        required
                        type="date"
                        min={localDateValue(new Date())}
                        max={localDateValue(maxDeliveryDate)}
                        value={scheduledDeliveryDate}
                        onChange={(event) => setScheduledDeliveryDate(event.target.value)}
                      />
                    </label>
                    <label className="checkout-address">
                      <span>Delivery time</span>
                      <select required value={deliveryTimeSlot} onChange={(event) => setDeliveryTimeSlot(event.target.value)}>
                        <option value="MORNING">8:00–11:00</option>
                        <option value="MIDDAY">11:00–14:00</option>
                        <option value="AFTERNOON">14:00–17:00</option>
                        <option value="EVENING">17:00–20:00</option>
                      </select>
                    </label>
                  </div>
                )}
                {checkoutMessage && <p className="checkout-note" role="status">{checkoutMessage}</p>}
              </div>
            </div>

            <div className="drawer-footer">
              <div className="checkout-summary">
                <div className="checkout-line"><span>Subtotal</span><strong>₹{subtotal}</strong></div>
                <div className="checkout-line muted"><span>Payment</span><span>Cash on delivery</span></div>
              </div>
              <button
                type="button"
                className="button button-dark checkout-button"
                onClick={placeOrder}
                disabled={submitting || checking || undeliverableItems.length > 0}
              >
                {submitting ? "Placing order…" : checking ? "Checking delivery…" : "Place COD order"} <ArrowRight size={16} />
              </button>
              <div className="drawer-footer-links">
                {!isConsumerSignedIn && (
                  <Link className="cart-login-link" to="/login">Sign in as a consumer to place your order</Link>
                )}
                <button type="button" className="text-button clear-cart" onClick={() => dispatch(clearCart())}>Clear basket</button>
              </div>
            </div>
          </>
        )}
      </aside>
    </div>
  );
}

function localDateValue(date) {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}
