import { lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useDispatch, useSelector } from "react-redux";
import {
  ArrowDown,
  ArrowRight,
  ArrowUpRight,
  Check,
  ChevronDown,
  CircleHelp,
  Clock3,
  Heart,
  Leaf,
  MapPin,
  Menu,
  Minus,
  Plus,
  Search,
  ShoppingBasket,
  ShoppingCart,
  SlidersHorizontal,
  Sprout,
  Star,
  Truck,
  UserRound,
  X,
} from "lucide-react";
import { Link } from "react-router-dom";
import { addToCart, clearCart, removeFromCart, updateQuantity } from "../store/cartSlice.js";
import { categories } from "../data/products.js";
import { ordersApi, productsApi } from "../api/client.js";
import LocationDrawer from "../components/LocationDrawer.jsx";
import { getSavedLocation, saveLocation } from "../utils/location.js";
const CoordinatePicker = lazy(() => import("../components/CoordinatePicker.jsx"));

function Logo() {
  return (
    <Link className="brand" to="/" aria-label="FarmFresh home">
      <span className="brand-mark"><Sprout size={21} strokeWidth={2.35} /></span>
      <span>farm<span>fresh</span></span>
    </Link>
  );
}

function ProductCard({ product, onAdd, added }) {
  const [saved, setSaved] = useState(false);
  const stockQuantity = Number(product.stockQuantity);
  const outOfStock = !Number.isFinite(stockQuantity) || stockQuantity <= 0;

  return (
    <article className="product-card">
      <div className="product-image-wrap" style={{ backgroundColor: product.color }}>
        <img src={product.image} alt={product.imageAlt} loading="lazy" />
        <span className="product-badge">{product.badge}</span>
        <button
          className={`icon-button favorite-button${saved ? " saved" : ""}`}
          onClick={() => setSaved(!saved)}
          aria-label={`${saved ? "Remove" : "Save"} ${product.name} ${saved ? "from" : "to"} wishlist`}
          aria-pressed={saved}
        >
          <Heart size={17} fill={saved ? "currentColor" : "none"} />
        </button>
      </div>
      <div className="product-info">
        <div className="product-meta">
          {product.rating != null && <span><Star size={13} fill="currentColor" /> {product.rating.toFixed(1)}</span>}
          <span className="product-farm">{product.farm}</span>
        </div>
        <h3>{product.name}</h3>
        <p className="product-location"><MapPin size={13} /> {product.location}</p>
        <div className="product-buy-row">
          <div className="product-price-group">
            <p className="product-price">₹{product.price}<span> / {product.unit}</span></p>
            <small className={`product-stock${outOfStock ? " out-of-stock" : ""}`}>
              {outOfStock ? "Out of stock" : `${stockQuantity} ${product.unit} available`}
            </small>
          </div>
          <button
            className={`add-button${added ? " added" : ""}`}
            onClick={() => onAdd(product)}
            aria-label={`Add ${product.name} to cart`}
            disabled={outOfStock}
          >
            {added ? <Check size={17} /> : <Plus size={17} />}
          </button>
        </div>
      </div>
    </article>
  );
}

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

function CartDrawer({ open, onClose, items, dispatch, onOrderPlaced }) {
  const [checkoutMessage, setCheckoutMessage] = useState("");
  const [deliveryAddress, setDeliveryAddress] = useState("");
  const [deliveryLatitude, setDeliveryLatitude] = useState(null);
  const [deliveryLongitude, setDeliveryLongitude] = useState(null);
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
    if (deliveryLatitude == null || deliveryLongitude == null) {
      setCheckoutMessage("Choose the delivery point on the map so your rider can find you.");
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
        deliveryLatitude,
        deliveryLongitude,
      });
      dispatch(clearCart());
      setDeliveryAddress("");
      setDeliveryLatitude(null);
      setDeliveryLongitude(null);
      setDeliveryMode("ASAP");
      setScheduledDeliveryDate(localDateValue(new Date()));
      setDeliveryTimeSlot("MORNING");
      const timeLabel = { ASAP: "as soon as possible", MORNING: "8:00–11:00", MIDDAY: "11:00–14:00", AFTERNOON: "14:00–17:00", EVENING: "17:00–20:00" }[data.deliveryTimeSlot];
      setCheckoutMessage(`Order placed! Your order ID is ${data.id}. Delivery is ${data.deliveryTimeSlot === "ASAP" ? timeLabel : `scheduled for ${data.scheduledDeliveryDate} (${timeLabel})`}. Payment is cash on delivery.`);
      await onOrderPlaced();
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
                    <div className="cart-item" key={item.id}>
                      <img src={item.image} alt={item.imageAlt || item.name} />
                      <div className="cart-item-detail">
                        <strong className="cart-item-name">{item.name}</strong>
                        <span className="cart-item-unit-price">₹{item.price} / {item.unit}</span>
                        {hasStock && (
                          <small className="cart-item-stock">
                            {stockQuantity <= 0 ? "Out of stock" : `${stockQuantity} ${item.unit} available`}
                          </small>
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
                    latitude={deliveryLatitude}
                    longitude={deliveryLongitude}
                    onChange={(latitude, longitude) => {
                      setDeliveryLatitude(latitude);
                      setDeliveryLongitude(longitude);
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
                disabled={submitting}
              >
                {submitting ? "Placing order…" : "Place COD order"} <ArrowRight size={16} />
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

function Header({ cartCount, onCartOpen, search, setSearch, location, onLocationOpen }) {
  const [menuOpen, setMenuOpen] = useState(false);
  const role = localStorage.getItem("farmconnect-role");
  const profileName = localStorage.getItem("farmconnect-name");
  const accountPath = {
    ADMIN: "/admin/dashboard",
    FARMER: localStorage.getItem("farmconnect-status") === "PENDING_APPROVAL"
      ? "/farmer/pending"
      : "/farmer/dashboard",
    CONSUMER: "/consumer/dashboard",
  }[role];
  return (
    <>
      <div className="announcement">
        <span>Good food travels better when it doesn’t travel far.</span>
        <button type="button" className="announcement-location" onClick={onLocationOpen} aria-label={location ? `Change delivery location, currently ${location.label}` : "Select delivery location"}>
          <MapPin size={13} /> {location ? `Delivering to ${location.label}` : "Select location"} <ChevronDown size={13} />
        </button>
      </div>
      <header className="site-header">
        <div className="header-inner">
          <button
            type="button"
            className="mobile-menu icon-button"
            onClick={() => setMenuOpen(!menuOpen)}
            aria-label="Toggle navigation"
            aria-expanded={menuOpen}
            aria-controls="main-navigation"
          >
            {menuOpen ? <X size={19} /> : <Menu size={19} />}
          </button>
          <Logo />
          <nav id="main-navigation" className={`main-nav${menuOpen ? " nav-open" : ""}`} aria-label="Main navigation">
            <a href="#shop" onClick={() => setMenuOpen(false)}>Shop the harvest</a>
            <a href="#farms" onClick={() => setMenuOpen(false)}>Meet the farms</a>
            <a href="#how-it-works" onClick={() => setMenuOpen(false)}>Our story</a>
          </nav>
          <div className="header-actions">
            <label className="header-search">
              <Search size={16} />
              <input value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Find something good" />
              <span className="search-shortcut">⌘ K</span>
            </label>
            {accountPath ? (
              <>
                <Link to={accountPath} className="account-link profile-link">
                  <UserRound size={15} /> {profileName || "My profile"}
                </Link>
                {role === "CONSUMER" && (
                  <Link to="/consumer/orders" className="header-get-started">My Orders <ArrowRight size={14} /></Link>
                )}
              </>
            ) : (
              <>
                <Link to="/auth" className="account-link">Sign in</Link>
                <Link to="/auth" className="header-get-started">Get started <ArrowRight size={14} /></Link>
              </>
            )}
            <button className="basket-button" onClick={onCartOpen} aria-label={`Open basket with ${cartCount} items`}>
              <ShoppingCart size={17} />
              <span className="basket-label">Basket</span>
              <span className="basket-count">{cartCount}</span>
            </button>
          </div>
        </div>
      </header>
    </>
  );
}

export default function Home() {
  const dispatch = useDispatch();
  const items = useSelector((state) => state.cart.items);
  const [products, setProducts] = useState([]);
  const [catalogLoading, setCatalogLoading] = useState(true);
  const [catalogError, setCatalogError] = useState("");
  const [search, setSearch] = useState("");
  const [activeCategory, setActiveCategory] = useState("all");
  const [cartOpen, setCartOpen] = useState(false);
  const [lastAdded, setLastAdded] = useState("");
  const [sortBy, setSortBy] = useState("featured");
  const [location, setLocation] = useState(() => getSavedLocation());
  const [locationOpen, setLocationOpen] = useState(false);
  const backgroundRef = useRef(null);
  const cartCount = items.reduce((sum, item) => sum + item.quantity, 0);

  useEffect(() => {
    const node = backgroundRef.current;
    if (!node) return undefined;
    if (cartOpen) {
      node.inert = true;
      node.setAttribute("aria-hidden", "true");
    } else {
      node.inert = false;
      node.removeAttribute("aria-hidden");
    }
    return () => {
      node.inert = false;
      node.removeAttribute("aria-hidden");
    };
  }, [cartOpen]);

  const reloadProducts = useCallback(async () => {
    setCatalogLoading(true);
    try {
      const { data } = await productsApi.search();
      setProducts(data.map((product) => ({
        ...product,
        category: (product.category || "produce").toLowerCase(),
        farm: product.farmName,
        image: product.imageUrl || "https://images.unsplash.com/photo-1546094096-0df4bcaaa337?auto=format&fit=crop&w=900&q=85",
        imageAlt: product.name,
        color: "#e9dfc8",
        badge: product.stockQuantity < 6 ? "Almost gone" : "Fresh harvest",
      })));
      setCatalogError("");
    } catch {
      setCatalogError("We couldn’t load the live harvest. Please refresh and try again.");
    } finally {
      setCatalogLoading(false);
    }
  }, []);

  useEffect(() => {
    void reloadProducts();
  }, [reloadProducts]);

  const filteredProducts = useMemo(() => {
    const term = search.trim().toLowerCase();
    let result = products.filter((product) => {
      const matchesCategory = activeCategory === "all" || product.category === activeCategory;
      const matchesSearch = !term || [product.name, product.farm, product.location, product.category].some((value) => value.toLowerCase().includes(term));
      return matchesCategory && matchesSearch;
    });
    if (sortBy === "price-low") result = [...result].sort((a, b) => a.price - b.price);
    if (sortBy === "rating") result = [...result].sort((a, b) => b.rating - a.rating);
    return result;
  }, [products, activeCategory, search, sortBy]);

  const handleAdd = (product) => {
    dispatch(addToCart(product));
    setLastAdded(product.id);
    window.setTimeout(() => setLastAdded(""), 900);
  };

  return (
    <div className="app-shell">
      <div ref={backgroundRef} className="app-shell-content">
      <Header cartCount={cartCount} onCartOpen={() => setCartOpen(true)} search={search} setSearch={setSearch} location={location} onLocationOpen={() => setLocationOpen(true)} />
      <main>
        <section className="hero">
          <div className="hero-copy">
            <p className="eyebrow"><span className="eyebrow-line" /> A LITTLE CLOSER TO THE SOURCE</p>
            <h1>From good soil<br />to <em>your table.</em></h1>
            <p className="hero-description">A better kind of grocery run. Shop what’s in season, meet the people who grew it, and taste the difference a little distance makes.</p>
            <div className="hero-actions">
              <a className="button button-dark" href="#shop">Shop this week’s harvest <ArrowRight size={16} /></a>
              <a className="button button-link" href="#how-it-works">How it works <ArrowDown size={15} /></a>
            </div>
            <div className="hero-proof">
              <div className="avatar-stack" aria-hidden="true">
                <img src="https://images.unsplash.com/photo-1500648767791-00dcc994a43e?auto=format&fit=crop&w=80&q=75" alt="" />
                <img src="https://images.unsplash.com/photo-1534528741775-53994a69daeb?auto=format&fit=crop&w=80&q=75" alt="" />
                <img src="https://images.unsplash.com/photo-1506794778202-cad84cf45f1d?auto=format&fit=crop&w=80&q=75" alt="" />
              </div>
              <p><strong>1,200+ happy homes</strong><br />shopping local this week</p>
            </div>
          </div>
          <div className="hero-art">
            <img className="hero-main-image" src="https://images.unsplash.com/photo-1500382017468-9049fed747ef?auto=format&fit=crop&w=1400&q=90" alt="Golden evening light over a lush farm field" />
            <div className="hero-photo-caption"><span className="caption-dot" /> GROWN WITH CARE, NEAR YOU</div>
            <div className="floating-note">
              <span className="floating-note-icon"><Leaf size={17} /></span>
              <div><strong>Picked at its peak</strong><span>From soil to doorstep in 24 hrs</span></div>
            </div>
            <div className="hero-index">01 <span /> 03</div>
          </div>
        </section>

        <section className="values-strip" id="how-it-works">
          <div><span className="value-icon"><Sprout size={19} /></span><p><strong>Grown with intention</strong><span>Real farms, real people</span></p></div>
          <div><span className="value-icon"><Clock3 size={19} /></span><p><strong>Picked in season</strong><span>Freshness has a calendar</span></p></div>
          <div><span className="value-icon"><Truck size={19} /></span><p><strong>Delivered with care</strong><span>Shorter trips, happier food</span></p></div>
          <a href="#farms">A little more about us <ArrowUpRight size={15} /></a>
        </section>

        <section className="market-section" id="shop">
          <div className="section-heading">
            <div>
              <p className="eyebrow"><span className="eyebrow-line" /> THE GOOD STUFF, RIGHT NOW</p>
              <h2>This week’s <em>harvest.</em></h2>
              <p className="section-subtitle">A small, good selection from farms around you. Here for a season, not forever.</p>
            </div>
            <a className="view-all-link" href="#shop">See everything <ArrowRight size={15} /></a>
          </div>
          <div className="category-row" role="tablist" aria-label="Product categories">
            {categories.map((category) => (
              <button
                key={category.id}
                className={`category-chip${activeCategory === category.id ? " active" : ""}`}
                onClick={() => setActiveCategory(category.id)}
                role="tab"
                aria-selected={activeCategory === category.id}
              >
                <span>{category.icon}</span>{category.name}
              </button>
            ))}
            <label className="sort-select"><SlidersHorizontal size={15} /><select value={sortBy} onChange={(event) => setSortBy(event.target.value)} aria-label="Sort products">
              <option value="featured">Featured</option>
              <option value="price-low">Price: low to high</option>
              <option value="rating">Top rated</option>
            </select><ChevronDown size={13} /></label>
          </div>
          {catalogLoading ? (
            <div className="no-results"><p>Finding fresh harvests from local farms…</p></div>
          ) : catalogError ? (
            <div className="no-results"><h3>Marketplace unavailable</h3><p>{catalogError}</p></div>
          ) : filteredProducts.length ? (
            <div className="product-grid">
              {filteredProducts.map((product) => (
                <ProductCard key={product.id} product={product} onAdd={handleAdd} added={lastAdded === product.id} />
              ))}
            </div>
          ) : (
            <div className="no-results">
              <Search size={24} />
              <h3>{products.length ? "No harvests match those filters." : "No harvest listed just yet."}</h3>
              <p>{products.length ? "Try a different search or pick another category." : "Approved farmers can publish their produce here as it’s harvested."}</p>
              <button className="text-button" onClick={() => { setSearch(""); setActiveCategory("all"); }}>Clear filters</button>
            </div>
          )}
          <div className="season-note"><span className="season-flower">✳</span><p>Our shelves change with the seasons. <strong>That’s kind of the point.</strong></p><span className="season-rule" /></div>
        </section>

        <section className="farm-feature" id="farms">
          <div className="farm-feature-image">
            <img src="https://images.unsplash.com/photo-1500382017468-9049fed747ef?auto=format&fit=crop&w=1200&q=85" alt="Rows of crops growing in a nearby farm field" loading="lazy" />
            <span className="image-stamp"><Sprout size={17} /> GROWN NEARBY</span>
          </div>
          <div className="farm-feature-copy">
            <p className="eyebrow"><span className="eyebrow-line" /> PEOPLE BEFORE PRODUCE</p>
            <h2>Good food starts<br />with <em>good people.</em></h2>
            <p>Every farm here has a name, a face, and a way of doing things we believe in. Get to know your growers, ask the curious questions, and feel a little closer to what’s on your plate.</p>
            <a className="button button-dark" href="#shop">Meet our farmers <ArrowRight size={16} /></a>
            <div className="farm-note"><span><MapPin size={15} /></span><p><strong>Meadow & Root Farm</strong><br />Nashik, Maharashtra · 178 km away</p><ArrowUpRight size={15} /></div>
          </div>
        </section>
        <section className="newsletter">
          <div><p className="eyebrow">A NOTE FROM THE FIELDS</p><h2>Good things grow <em>in good company.</em></h2><p>Seasonal notes, new farm friends, and the occasional very good tomato.</p></div>
          <form onSubmit={(event) => { event.preventDefault(); event.currentTarget.reset(); window.alert("Thanks for joining us. Newsletter signup will be available soon."); }}>
            <label className="sr-only" htmlFor="newsletter-email">Your email address</label>
            <input id="newsletter-email" type="email" placeholder="Your email address" required />
            <button className="button button-dark" type="submit">Count me in <ArrowRight size={16} /></button>
          </form>
          <span className="newsletter-leaf"><Leaf size={120} strokeWidth={0.8} /></span>
        </section>
      </main>
      <footer className="site-footer">
        <div className="footer-main">
          <div className="footer-brand"><Logo /><p>Good food, closer to home.<br />A little more human, a lot more local.</p></div>
          <div><p className="footer-heading">EXPLORE</p><a href="#shop">This week’s harvest</a><a href="#farms">The farms</a><a href="#how-it-works">Our story</a></div>
          <div><p className="footer-heading">HERE TO HELP</p><a href="mailto:hello@farmfresh.local">Get in touch</a><a href="#how-it-works">FAQs</a><a href="#shop">Delivery info</a></div>
          <div className="footer-social"><p className="footer-heading">FOLLOW THE GOOD</p><span>Good food looks good on you.</span><a href="#top">Instagram <ArrowUpRight size={13} /></a></div>
        </div>
        <div className="footer-bottom">        <span>© {new Date().getFullYear()} FarmFresh. Made with care, close to home.</span><span>Growing better, together <span className="footer-heart">♥</span></span></div>
      </footer>
      <button className="help-button" aria-label="Help"><CircleHelp size={17} /><span>Need a hand?</span></button>
      </div>
      <CartDrawer
        open={cartOpen}
        onClose={() => setCartOpen(false)}
        items={items}
        dispatch={dispatch}
        onOrderPlaced={reloadProducts}
      />
      <LocationDrawer
        open={locationOpen}
        onClose={() => setLocationOpen(false)}
        onSelect={(nextLocation) => setLocation(saveLocation(nextLocation))}
      />
    </div>
  );
}
