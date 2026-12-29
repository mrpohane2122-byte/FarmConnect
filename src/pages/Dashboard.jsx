import { lazy, Suspense, useEffect, useRef, useState } from "react";
import {
  ArrowLeft,
  ArrowRight,
  BadgeCheck,
  Bell,
  Check,
  CircleDollarSign,
  Clock3,
  LogOut,
  Search,
  Sprout,
  Trash2,
  Truck,
} from "lucide-react";
import { Link, Navigate, useNavigate } from "react-router-dom";
import NotificationBell from "../components/NotificationBell.jsx";
import ImageUpload from "../components/ImageUpload.jsx";
import {
  authApi,
  clearSession,
  farmerProfileApi,
  notificationsApi,
  ordersApi,
  productsApi,
  reviewsApi,
} from "../api/client.js";

const ActiveDeliveryRadar = lazy(() => import("../components/ActiveDeliveryRadar.jsx"));
const AdminControlTower = lazy(() => import("../components/AdminControlTower.jsx"));
const CoordinatePicker = lazy(() => import("../components/CoordinatePicker.jsx"));
const LiveOrderTracking = lazy(() => import("../components/LiveOrderTracking.jsx"));

const dashboardFor = (role) => ({
  ADMIN: "/admin/dashboard",
  FARMER: "/farmer/dashboard",
  CONSUMER: "/consumer/dashboard",
  DELIVERY_PARTNER: "/delivery/dashboard",
}[role] || "/login");
const deliveryTimeLabels = {
  ASAP: "As soon as possible",
  MORNING: "8:00–11:00",
  MIDDAY: "11:00–14:00",
  AFTERNOON: "14:00–17:00",
  EVENING: "17:00–20:00",
};
const deliveryCodeFromNotification = (notification) => {
  const title = notification.title?.toLowerCase() || "";
  const message = notification.message || "";
  if (!title.includes("delivery") || !message.toLowerCase().includes("delivery code")) return null;
  return message.match(/delivery code\s*:?\s*(\d{4})/i)?.[1] || null;
};

export default function Dashboard({ requiredRole, pending = false, pendingRole = "FARMER", ordersOnly = false }) {
  const navigate = useNavigate();
  const token = localStorage.getItem("farmconnect-token");
  const role = localStorage.getItem("farmconnect-role");
  const [name, setName] = useState(localStorage.getItem("farmconnect-name") || "Neighbor");

  if (pending) {
    if (role !== pendingRole) return <Navigate to="/login" replace />;
    const pendingTitle = pendingRole === "DELIVERY_PARTNER" ? "Driver application" : "Farmer application";
    const pendingMessage = pendingRole === "DELIVERY_PARTNER"
      ? "Your driver details are with our team for review. We’ll activate your account after approval."
      : "Your farm details are with our team for review. We’ll activate your farmer account after approval.";
    return (
      <main className="auth-page">
        <Link to="/" className="auth-back"><ArrowLeft size={16} /> Back to the marketplace</Link>
        <section className="auth-card">
          <Link className="brand" to="/" aria-label="FarmFresh home"><span className="brand-mark"><Sprout size={21} strokeWidth={2.35} /></span><span>farm<span>fresh</span></span></Link>
          <div className="auth-illustration"><Clock3 size={27} /><span>{pendingTitle.toUpperCase()}</span></div>
          <p className="eyebrow">THANK YOU FOR APPLYING</p>
          <h1>One step <em>closer.</em></h1>
          <p className="auth-description">{pendingMessage}</p>
          <div className="auth-info"><Clock3 size={17} /><span>Application status: Pending approval. Your account stays locked until then.</span></div>
          <button className="button button-dark auth-continue" onClick={async () => {
            await authApi.logout().catch(() => {});
            clearSession();
            navigate("/");
          }}>Return to the marketplace <ArrowRight size={16} /></button>
        </section>
        <p className="auth-footnote">Connecting farms directly to consumers.</p>
      </main>
    );
  }

  if (!token) return <Navigate to="/login" replace />;
  if (role !== requiredRole) return <Navigate to={dashboardFor(role)} replace />;

  const logout = async () => {
    try {
      await authApi.logout();
    } finally {
      clearSession();
      navigate("/");
    }
  };

  const labels = {
    ADMIN: ["Admin workspace", "Your marketplace, at a glance.", "Review farmer applications and keep an eye on marketplace activity."],
    FARMER: ["Farmer workspace", "Welcome to your farm.", "Post this season’s harvest and manage incoming orders."],
    CONSUMER: ["Your account", "Good to have you here.", "See your FarmFresh orders and delivery details."],
    DELIVERY_PARTNER: ["Driver workspace", "Deliver good things.", "Choose nearby farm pickups and keep customers updated."],
  };
  const consumerOrdersLabels = ["YOUR PURCHASES", "My Orders", "Orders placed in the last 30 days."];
  const [eyebrow, title, description] = role === "CONSUMER" && ordersOnly
    ? consumerOrdersLabels
    : labels[role] || labels.CONSUMER;

  return (
    <main className="portal-page">
      <header className="portal-header">
        <Link to="/" className="brand"><span className="brand-mark"><Sprout size={21} strokeWidth={2.35} /></span><span>farm<span>fresh</span></span></Link>
        <div className="portal-account">
          <span>{name}</span>
          <NotificationBell />
          {role === "CONSUMER" && (
            <Link className="button button-link" to={ordersOnly ? "/consumer/dashboard" : "/consumer/orders"}>
              {ordersOnly ? "Account" : "My Orders"}
            </Link>
          )}
          <button className="button button-link" onClick={logout}><LogOut size={15} /> Sign out</button>
        </div>
      </header>
      <section className="portal-content">
        <div className="portal-welcome">
          <div className="portal-check"><BadgeCheck size={24} /></div>
          <p className="eyebrow">{eyebrow.toUpperCase()}</p>
          <h1>{title}</h1>
          <p>{description}</p>
        </div>
        {role === "ADMIN" && (
          <>
            <section className="admin-approvals">
              <div className="admin-section-heading"><div><p className="eyebrow">GROWING OUR COMMUNITY</p><h2>Farmer applications</h2></div></div>
              <AdminApplications />
            </section>
            <section className="admin-approvals">
              <div className="admin-section-heading"><div><p className="eyebrow">DELIVERY NETWORK</p><h2>Delivery partner applications</h2></div></div>
              <DeliveryPartnerApplications />
            </section>
            <AdminOrders />
            <Suspense fallback={<p className="dashboard-message">Loading live operations…</p>}>
              <AdminControlTower />
            </Suspense>
          </>
        )}
        {role === "FARMER" && <FarmerWorkspace onProfileNameChange={setName} />}
        {role === "CONSUMER" && (ordersOnly ? <ConsumerOrders /> : <ConsumerHome />)}
        {role === "DELIVERY_PARTNER" && <DeliveryWorkspace />}
      </section>
    </main>
  );
}

function ConsumerHome() {
  return (
    <section className="dashboard-panel">
      <div className="admin-section-heading"><div><p className="eyebrow">YOUR PURCHASES</p><h2>My Orders</h2></div></div>
      <p className="dashboard-message">Review orders placed in the last 30 days, or browse fresh harvests from local farms.</p>
      <Link to="/consumer/orders" className="button button-dark">View my orders <ArrowRight size={16} /></Link>
    </section>
  );
}

function DeliveryWorkspace() {
  return (
    <Suspense fallback={<p className="dashboard-message">Loading delivery partner tools…</p>}>
      <ActiveDeliveryRadar />
    </Suspense>
  );
}

const emptyProduct = {
  name: "",
  description: "",
  category: "vegetables",
  price: "",
  unit: "kg",
  stockQuantity: "1",
  harvestDate: "",
  imageUrl: "",
};

function FarmerWorkspace({ onProfileNameChange }) {
  const [products, setProducts] = useState([]);
  const [orders, setOrders] = useState([]);
  const [analytics, setAnalytics] = useState(null);
  const [notifications, setNotifications] = useState([]);
  const [reviews, setReviews] = useState([]);
  const [profile, setProfile] = useState(null);
  const [profileForm, setProfileForm] = useState(null);
  const [profileMessage, setProfileMessage] = useState("");
  const [form, setForm] = useState(emptyProduct);
  const [message, setMessage] = useState("");
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [profileSaving, setProfileSaving] = useState(false);
  const [busyOrder, setBusyOrder] = useState("");
  const [activeStatus, setActiveStatus] = useState("ALL");
  const [search, setSearch] = useState("");
  const [sortOrder, setSortOrder] = useState("newest");
  const [dateFrom, setDateFrom] = useState("");
  const [dateTo, setDateTo] = useState("");
  const [rejecting, setRejecting] = useState("");
  const [rejectionReason, setRejectionReason] = useState("OUT_OF_STOCK");
  const [rejectionDetails, setRejectionDetails] = useState("");
  const productImageRef = useRef(null);

  const reload = async () => {
    const [productResponse, orderResponse, analyticsResponse, notificationResponse, reviewResponse] = await Promise.all([
      productsApi.farmerList(),
      ordersApi.farmerOrders(),
      ordersApi.farmerAnalytics(),
      notificationsApi.list(),
      reviewsApi.farmerList(),
    ]);
    setProducts(productResponse.data);
    setOrders(orderResponse.data);
    setAnalytics(analyticsResponse.data);
    setNotifications(notificationResponse.data);
    setReviews(reviewResponse.data);
  };

  useEffect(() => {
    let active = true;
    const refresh = () => reload()
      .catch(() => {
        if (active) setMessage("Couldn’t refresh your farm dashboard. Please try again.");
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    refresh();
    const interval = window.setInterval(refresh, 10000);
    return () => {
      active = false;
      window.clearInterval(interval);
    };
  }, []);

  useEffect(() => {
    let active = true;
    farmerProfileApi.get()
      .then(({ data }) => {
        if (!active) return;
        setProfile(data);
        setProfileForm({
          name: data.name,
          phone: data.phone || "",
          farmName: data.farmName || "",
          farmAddress: data.farmAddress || "",
          village: data.village || "",
          district: data.district || "",
          state: data.state || "",
          pincode: data.pincode || "",
          farmSize: data.farmSize || "",
          primaryCrops: data.primaryCrops || "",
          latitude: data.latitude ?? "",
          longitude: data.longitude ?? "",
        });
      })
      .catch(() => {
        if (active) setProfileMessage("Couldn’t load your profile settings.");
      });
    return () => { active = false; };
  }, []);

  const submitProduct = async (event) => {
    event.preventDefault();
    setMessage("");
    setSaving(true);
    let uploadFailed = false;
    try {
      const { data } = await productsApi.create({
        ...form,
        price: Number(form.price),
        stockQuantity: Number(form.stockQuantity),
        harvestDate: form.harvestDate || null,
        imageUrl: form.imageUrl || null,
      });
      let product = data;
      try {
        const upload = await productImageRef.current?.uploadSelectedFile(data.id);
        if (upload?.data) product = { ...data, imageUrl: upload.data.url, imageId: upload.data.id };
      } catch {
        uploadFailed = true;
        setMessage("Your product was published, but the image upload failed. You can retry it below.");
      }
      setProducts((current) => [...current, product].sort((a, b) => a.name.localeCompare(b.name)));
      setForm(emptyProduct);
      if (!uploadFailed) setMessage("Your harvest listing is now live in the marketplace.");
    } catch (error) {
      setMessage(error.response?.data?.message || "Couldn’t publish this product. Check the details and try again.");
    } finally {
      setSaving(false);
    }
  };

  const removeProduct = async (id) => {
    setMessage("");
    try {
      await productsApi.remove(id);
      setProducts((current) => current.filter((product) => product.id !== id));
    } catch (error) {
      setMessage(error.response?.data?.message || "Couldn’t remove this listing. Please try again.");
    }
  };

  const submitProfile = async (event) => {
    event.preventDefault();
    setProfileMessage("");
    setProfileSaving(true);
    try {
      const { data } = await farmerProfileApi.update({
        ...profileForm,
        farmSize: Number(profileForm.farmSize),
        latitude: profileForm.latitude === "" ? null : Number(profileForm.latitude),
        longitude: profileForm.longitude === "" ? null : Number(profileForm.longitude),
      });
      setProfile(data);
      setProfileForm({
        ...profileForm,
        name: data.name,
        phone: data.phone || "",
      });
      localStorage.setItem("farmconnect-name", data.name);
      onProfileNameChange(data.name);
      setProfileMessage("Your profile and farm details were saved.");
    } catch (error) {
      setProfileMessage(error.response?.data?.message || "Couldn’t save your profile. Check the details and try again.");
    } finally {
      setProfileSaving(false);
    }
  };

  const updateOrder = async (order, status, extra = {}) => {
    setMessage("");
    setBusyOrder(order.farmerOrderId);
    try {
      await ordersApi.updateFarmerOrder(order.farmerOrderId, { status, ...extra });
      setRejecting("");
      setMessage(`Order ${order.orderNumber} updated to ${status.replaceAll("_", " ")}.`);
      await reload();
    } catch (error) {
      setMessage(error.response?.data?.message || "Couldn’t update this order. Please try again.");
    } finally {
      setBusyOrder("");
    }
  };

  const markPaymentReceived = async (order) => {
    setBusyOrder(order.farmerOrderId);
    setMessage("");
    try {
      await ordersApi.markPaymentReceived(order.farmerOrderId);
      setMessage(`COD payment recorded for ${order.orderNumber}.`);
      await reload();
    } catch (error) {
      setMessage(error.response?.data?.message || "Couldn’t record the payment.");
    } finally {
      setBusyOrder("");
    }
  };

  const markNotificationRead = async (notification) => {
    try {
      await notificationsApi.markRead(notification.id);
      setNotifications((current) => current.map((item) => item.id === notification.id ? { ...item, read: true } : item));
    } catch {
      setMessage("Couldn’t mark the notification as read.");
    }
  };

  const printInvoice = (order) => {
    const invoiceWindow = window.open("", "_blank");
    if (!invoiceWindow) {
      setMessage("Allow pop-ups to print this invoice.");
      return;
    }
    const safe = (value) => String(value ?? "").replace(/[&<>"']/g, (character) => ({
      "&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;",
    }[character]));
    invoiceWindow.document.write(`<!doctype html><html><head><title>Invoice ${safe(order.orderNumber)}</title>
      <style>body{font:14px Arial,sans-serif;max-width:760px;margin:40px auto;color:#263d2e}
      h1{font-size:24px}table{width:100%;border-collapse:collapse;margin:24px 0}
      th,td{text-align:left;padding:10px;border-bottom:1px solid #ddd} .total{text-align:right;font-size:18px}</style>
      </head><body><h1>FarmFresh invoice</h1><p>Invoice date: ${safe(new Date().toLocaleDateString())}</p>
      <p><strong>Order:</strong> ${safe(order.orderNumber)}<br><strong>Farm:</strong> ${safe(order.farmName)}
      <br><strong>Customer:</strong> ${safe(order.consumerName)}<br><strong>Delivery:</strong> ${safe(order.deliveryAddress)}</p>
      <table><thead><tr><th>Product</th><th>Quantity</th><th>Unit price</th><th>Total</th></tr></thead>
      <tbody><tr><td>${safe(order.productName)}</td><td>${safe(order.quantity)} ${safe(order.unit)}</td>
      <td>₹${safe(order.price)}</td><td>₹${safe(order.subtotal)}</td></tr></tbody></table>
      <p>Tax: ₹0.00 (not configured)</p><p class="total"><strong>Total: ₹${safe(order.subtotal)}</strong></p>
      <script>window.onload=()=>window.print();</script></body></html>`);
    invoiceWindow.document.close();
  };

  const statuses = [
    ["ALL", "All orders"], ["PENDING", "Pending"], ["ACCEPTED", "Accepted"],
    ["PREPARING", "Preparing"], ["READY_FOR_PICKUP", "Ready for pickup"],
    ["SHIPPED", "Shipped"], ["OUT_FOR_DELIVERY", "Out for delivery"],
    ["DELIVERED", "Delivered"], ["REJECTED", "Rejected"], ["CANCELLED", "Cancelled"],
  ];
  const visibleOrders = orders.filter((order) => {
    const matchesStatus = activeStatus === "ALL" || order.status === activeStatus;
    const needle = search.trim().toLowerCase();
    const matchesSearch = !needle || [
      order.orderNumber, order.consumerName, order.productName, order.deliveryAddress,
    ].some((value) => value?.toLowerCase().includes(needle));
    const date = order.orderedAt?.slice(0, 10);
    return matchesStatus && matchesSearch && (!dateFrom || date >= dateFrom) && (!dateTo || date <= dateTo);
  }).sort((left, right) => {
    if (sortOrder === "oldest") return new Date(left.orderedAt) - new Date(right.orderedAt);
    if (sortOrder === "amount-high") return Number(right.subtotal) - Number(left.subtotal);
    if (sortOrder === "amount-low") return Number(left.subtotal) - Number(right.subtotal);
    return new Date(right.orderedAt) - new Date(left.orderedAt);
  });

  return (
    <div className="dashboard-workspace">
      <nav className="dashboard-module-nav" aria-label="Farmer dashboard sections">
        <a href="#overview">Overview</a><a href="#products">Products</a><a href="#inventory">Inventory</a>
        <a href="#orders">Orders</a><a href="#earnings">Earnings</a><a href="#reviews">Reviews</a>
        <a href="#notifications">Notifications</a><a href="#profile">Profile</a>
      </nav>
      <section className="farmer-overview" id="overview">
        <MetricCard title="Total revenue" value={analytics?.totalRevenue} detail="Confirmed COD payments" currency />
        <MetricCard title="Today" value={analytics?.todayRevenue} detail="Revenue today" currency />
        <MetricCard title="This month" value={analytics?.monthlyRevenue} detail="Monthly revenue" currency />
        <MetricCard title="This year" value={analytics?.yearlyRevenue} detail={`${analytics?.deliveredOrders || 0} delivered orders`} currency />
        <MetricCard title="Pending payments" value={analytics?.pendingPayments} detail="Delivered, awaiting COD confirmation" currency />
        <MetricCard title="Pending orders" value={analytics?.pendingOrders} detail={`${analytics?.lowStockProducts || 0} low-stock products`} />
      </section>
      <section className="farmer-analytics-grid" id="earnings">
        <RevenueChart title="Daily sales · last 7 days" points={analytics?.dailySales || []} />
        <RevenueChart title="Revenue trend · last 12 months" points={analytics?.monthlySales || []} />
        <TopCropChart crops={analytics?.topSellingCrops || []} />
      </section>

      <section className="dashboard-panel">
        <div className="admin-section-heading" id="products"><div><p className="eyebrow">PRODUCT MANAGEMENT</p><h2>Add a harvest</h2></div></div>
        <form className="product-form" onSubmit={submitProduct}>
          <label>Product name<input required maxLength="160" value={form.name} onChange={(event) => setForm({ ...form, name: event.target.value })} placeholder="e.g. Fresh tomatoes" /></label>
          <label>Category<select value={form.category} onChange={(event) => setForm({ ...form, category: event.target.value })}><option value="vegetables">Vegetables</option><option value="fruits">Fruits</option><option value="dairy">Dairy & eggs</option><option value="grains">Grains</option><option value="pantry">Pantry</option></select></label>
          <label>Price (₹)<input required type="number" min="0.01" step="0.01" value={form.price} onChange={(event) => setForm({ ...form, price: event.target.value })} /></label>
          <label>Unit<input required maxLength="40" value={form.unit} onChange={(event) => setForm({ ...form, unit: event.target.value })} placeholder="kg, bunch, dozen…" /></label>
          <label>Available quantity<input required type="number" min="0" step="1" value={form.stockQuantity} onChange={(event) => setForm({ ...form, stockQuantity: event.target.value })} /></label>
          <label>Harvest date<input type="date" value={form.harvestDate} onChange={(event) => setForm({ ...form, harvestDate: event.target.value })} /></label>
          <label className="product-form-wide">Description<textarea maxLength="4000" value={form.description} onChange={(event) => setForm({ ...form, description: event.target.value })} placeholder="Tell shoppers what makes this harvest special." /></label>
          <div className="product-form-wide">
            <ImageUpload
              ref={productImageRef}
              label="Product image"
              description="A new upload replaces the URL-only image when you publish."
              onUpload={(file, progress, productId) => productsApi.uploadImage(productId, file, progress)}
            />
          </div>
          <button className="button button-dark" type="submit" disabled={saving}>{saving ? "Publishing…" : "Publish listing"} <ArrowRight size={15} /></button>
        </form>
      </section>

      {message && <p className="dashboard-message">{message}</p>}

      <section className="dashboard-panel">
        <div className="admin-section-heading" id="inventory"><div><p className="eyebrow">INVENTORY MANAGEMENT</p><h2>Harvest listings</h2></div></div>
        {loading ? <p className="dashboard-message">Loading your listings…</p> : products.length === 0 ? (
          <p className="dashboard-message">No listings yet. Publish your first harvest above.</p>
        ) : (
          <div className="dashboard-list">
            {products.map((product) => (
              <article className="dashboard-row inventory-row" key={product.id}>
                <div><strong>{product.name}</strong><span>₹{product.price} / {product.unit} · {product.stockQuantity} available · {product.category}{product.stockQuantity <= 5 ? " · LOW STOCK" : ""}</span></div>
                <ImageUpload
                  label="Product image"
                  value={product.imageUrl}
                  context={product.id}
                  compact
                  onUpload={(file, progress, productId) => productsApi.uploadImage(productId, file, progress)}
                  onUploaded={(data) => setProducts((current) => current.map((item) =>
                    item.id === product.id ? { ...item, imageUrl: data.url, imageId: data.id } : item))}
                />
                <button className="text-button" onClick={() => removeProduct(product.id)} aria-label={`Remove ${product.name}`}><Trash2 size={15} /> Remove</button>
              </article>
            ))}
          </div>
        )}
      </section>

      <section className="dashboard-panel" id="orders">
        <div className="admin-section-heading"><div><p className="eyebrow">ORDERS FROM SHOPPERS</p><h2>Orders management</h2></div></div>
        <div className="order-list-toolbar">
          <label><Search size={15} /><input value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Search order, customer, product" /></label>
          <label className="order-filter-label">From<input type="date" value={dateFrom} onChange={(event) => setDateFrom(event.target.value)} /></label>
          <label className="order-filter-label">To<input type="date" value={dateTo} onChange={(event) => setDateTo(event.target.value)} /></label>
          <label className="order-filter-label">Sort<select value={sortOrder} onChange={(event) => setSortOrder(event.target.value)}>
            <option value="newest">Newest first</option><option value="oldest">Oldest first</option>
            <option value="amount-high">Amount: high to low</option><option value="amount-low">Amount: low to high</option>
          </select></label>
        </div>
        <p className="order-refresh-note">Dashboard refreshes every 10 seconds.</p>
        <div className="order-status-tabs">
          {statuses.map(([value, label]) => (
            <button type="button" className={activeStatus === value ? "active" : ""} key={value} onClick={() => setActiveStatus(value)}>
              {label}{value === "PENDING" ? ` (${orders.filter((order) => order.status === value).length})` : ""}
            </button>
          ))}
        </div>
        {loading ? <p className="dashboard-message">Loading orders…</p> : visibleOrders.length === 0 ? (
          <p className="dashboard-message">No orders in this view yet.</p>
        ) : (
          <div className="dashboard-order-list">
            {visibleOrders.map((order) => (
              <article className="dashboard-order-card" key={order.farmerOrderId}>
                <div className="dashboard-order-heading">
                  <div><strong>{order.orderNumber}</strong><span>{new Date(order.orderedAt).toLocaleString()}</span></div>
                  <span className={`order-status-pill status-${order.status.toLowerCase()}`}>{order.status.replaceAll("_", " ")}</span>
                </div>
                <div className="dashboard-order-details">
                  <div><strong>{order.productName} × {order.quantity} {order.unit}</strong><span>{order.productCategory} · ₹{order.price} / {order.unit} · Amount ₹{order.subtotal}</span></div>
                  <div><strong>{order.consumerName}</strong><span>{order.consumerPhone || "No phone provided"}</span><small>{order.deliveryAddress}</small></div>
                  <div><strong>{order.paymentMethod} · {order.paymentStatus}</strong><span>{order.farmName}</span></div>
                </div>
                {order.rejectionReason && <p className="dashboard-message">Rejection: {order.rejectionReason}</p>}
                <p className="dashboard-message">Scheduled delivery: {order.scheduledDeliveryDate} · {deliveryTimeLabels[order.deliveryTimeSlot]}</p>
                {order.deliveryPartnerName && <p className="dashboard-message"><Truck size={14} /> Delivery partner: {order.deliveryPartnerName}</p>}
                {order.trackingNumber && <p className="dashboard-message"><Truck size={14} /> {order.courierPartner} · {order.trackingNumber} · Expected {order.expectedDeliveryDate}</p>}
                <div className="dashboard-order-actions">
                  {order.status === "PENDING" && (
                    <>
                      <button className="button button-dark" disabled={busyOrder === order.farmerOrderId} onClick={() => updateOrder(order, "ACCEPTED")}>Accept order <Check size={15} /></button>
                      <button className="text-button" onClick={() => { setRejecting(order.farmerOrderId); setRejectionDetails(""); }}>Reject</button>
                    </>
                  )}
                  {order.status === "ACCEPTED" && <button className="button button-dark" disabled={busyOrder === order.farmerOrderId} onClick={() => updateOrder(order, "PREPARING")}>Start preparing</button>}
                  {order.status === "PREPARING" && (profile?.latitude == null || profile?.longitude == null ? (
                    <a className="text-button" href="#profile">Set your farm pickup location in Profile before dispatch.</a>
                  ) : <button className="button button-dark" disabled={busyOrder === order.farmerOrderId} onClick={() => updateOrder(order, "READY_FOR_PICKUP")}>Ready for pickup</button>)}
                  {order.status === "READY_FOR_PICKUP" && <span className="dashboard-message">Waiting for a delivery partner to accept pickup.</span>}
                  {order.status === "SHIPPED" && <button className="button button-dark" disabled={busyOrder === order.farmerOrderId} onClick={() => updateOrder(order, "OUT_FOR_DELIVERY")}>Out for delivery</button>}
                  {order.status === "OUT_FOR_DELIVERY" && <button className="button button-dark" disabled={busyOrder === order.farmerOrderId} onClick={() => updateOrder(order, "DELIVERED")}>Mark delivered</button>}
                  {order.status === "DELIVERED" && order.paymentMethod === "COD" && order.paymentStatus !== "COMPLETED" && (
                    <button className="button button-dark" disabled={busyOrder === order.farmerOrderId} onClick={() => markPaymentReceived(order)}>Confirm COD received <CircleDollarSign size={15} /></button>
                  )}
                  {order.consumerPhone && <a className="text-button" href={`tel:${order.consumerPhone.replace(/[^\d+]/g, "")}`}>Contact customer</a>}
                  <button className="text-button" onClick={() => printInvoice(order)}>Print invoice</button>
                </div>
                {rejecting === order.farmerOrderId && (
                  <div className="order-inline-form">
                    <label>Reason
                      <select value={rejectionReason} onChange={(event) => setRejectionReason(event.target.value)}>
                        <option value="OUT_OF_STOCK">Out of stock</option>
                        <option value="PRODUCT_NOT_AVAILABLE">Product not available</option>
                        <option value="INSUFFICIENT_QUANTITY">Insufficient quantity</option>
                        <option value="HARVEST_NOT_READY">Harvest not ready</option>
                        <option value="OTHER">Other reason</option>
                      </select>
                    </label>
                    {rejectionReason === "OTHER" && <label>Details<textarea value={rejectionDetails} onChange={(event) => setRejectionDetails(event.target.value)} maxLength="400" /></label>}
                    <button className="button button-dark" disabled={busyOrder === order.farmerOrderId || (rejectionReason === "OTHER" && !rejectionDetails.trim())} onClick={() => updateOrder(order, "REJECTED", { rejectionReason, rejectionDetails })}>Confirm rejection</button>
                    <button className="text-button" onClick={() => setRejecting("")}>Keep order</button>
                  </div>
                )}
              </article>
            ))}
          </div>
        )}
      </section>

      <section className="dashboard-panel" id="notifications">
        <div className="admin-section-heading"><div><p className="eyebrow">IN-APP ALERTS · POLLED EVERY 10 SECONDS</p><h2><Bell size={20} /> Notifications</h2></div></div>
        {!notifications.length ? <p className="dashboard-message">No notifications yet. New orders will appear here.</p> : (
          <div className="dashboard-list">
            {notifications.slice(0, 8).map((notification) => (
              <article className={`dashboard-row${notification.read ? "" : " notification-unread"}`} key={notification.id}>
                <div><strong>{notification.title}</strong><span>{notification.message}</span><small>{new Date(notification.createdAt).toLocaleString()}</small></div>
                {!notification.read && <button className="text-button" onClick={() => markNotificationRead(notification)}>Mark read</button>}
              </article>
            ))}
          </div>
        )}
      </section>

      <section className="dashboard-panel" id="reviews">
        <div className="admin-section-heading"><div><p className="eyebrow">CUSTOMER FEEDBACK</p><h2>Farm reviews</h2></div></div>
        {!reviews.length ? <p className="dashboard-message">Reviews from verified delivered orders will appear here.</p> : (
          <div className="dashboard-list">
            {reviews.map((review) => (
              <article className="dashboard-row review-row" key={review.id}>
                <div>
                  <strong>{review.farmName} · {"★".repeat(review.rating)}{"☆".repeat(5 - review.rating)}</strong>
                  <span>{review.reviewerName} · {new Date(review.createdAt).toLocaleDateString()}</span>
                  {review.reviewText && <p>{review.reviewText}</p>}
                </div>
              </article>
            ))}
          </div>
        )}
      </section>

      <section className="dashboard-panel" id="profile">
        <div className="admin-section-heading"><div><p className="eyebrow">PROFILE SETTINGS</p><h2>Your farmer profile</h2></div></div>
        {profileMessage && <p className={`dashboard-message${profileMessage.startsWith("Couldn’t") ? " dashboard-error" : ""}`}>{profileMessage}</p>}
        {!profileForm && !profileMessage ? <p className="dashboard-message">Loading profile…</p> : null}
        {profileForm && (
          <form className="product-form" onSubmit={submitProfile}>
            <label>Full name<input required maxLength="120" value={profileForm.name} onChange={(event) => setProfileForm({ ...profileForm, name: event.target.value })} /></label>
            <label>Email<input value={profile.email} readOnly /></label>
            <label>Phone number<input maxLength="30" value={profileForm.phone} onChange={(event) => setProfileForm({ ...profileForm, phone: event.target.value })} /></label>
            <label>Farm name<input required maxLength="160" value={profileForm.farmName} onChange={(event) => setProfileForm({ ...profileForm, farmName: event.target.value })} /></label>
            <label>Farm address<input required maxLength="500" value={profileForm.farmAddress} onChange={(event) => setProfileForm({ ...profileForm, farmAddress: event.target.value })} /></label>
            <label>Village<input required maxLength="120" value={profileForm.village} onChange={(event) => setProfileForm({ ...profileForm, village: event.target.value })} /></label>
            <label>District<input required maxLength="120" value={profileForm.district} onChange={(event) => setProfileForm({ ...profileForm, district: event.target.value })} /></label>
            <label>State<input required maxLength="120" value={profileForm.state} onChange={(event) => setProfileForm({ ...profileForm, state: event.target.value })} /></label>
            <label>Pincode<input required maxLength="16" value={profileForm.pincode} onChange={(event) => setProfileForm({ ...profileForm, pincode: event.target.value })} /></label>
            <label>Farm size (acres)<input required type="number" min="0.01" step="0.01" value={profileForm.farmSize} onChange={(event) => setProfileForm({ ...profileForm, farmSize: event.target.value })} /></label>
            <label className="product-form-wide">Primary crops<input required maxLength="1200" value={profileForm.primaryCrops} onChange={(event) => setProfileForm({ ...profileForm, primaryCrops: event.target.value })} /></label>
            <div className="product-form-wide">
              <ImageUpload
                label="Farm cover image"
                value={profile.coverUrl}
                autoUpload
                onUpload={(file, progress) => farmerProfileApi.uploadCover(file, progress)}
                onUploaded={(data) => setProfile((current) => ({ ...current, coverUrl: data.url }))}
                onRemove={() => farmerProfileApi.deleteCover()
                  .then(() => setProfile((current) => ({ ...current, coverUrl: null })))}
              />
            </div>
            <div className="product-form-wide">
              <ImageUpload
                label="Farm gallery"
                description="Add up to 10 images."
                multiple
                maxItems={10}
                currentImages={profile.gallery || []}
                autoUpload
                onUpload={(file, progress) => farmerProfileApi.uploadGallery(file, progress)}
                onUploaded={(data) => setProfile((current) => ({
                  ...current,
                  gallery: [...(current.gallery || []), data],
                }))}
                onRemove={(imageId) => farmerProfileApi.deleteGallery(imageId)
                  .then(() => setProfile((current) => ({
                    ...current,
                    gallery: (current.gallery || []).filter((image) => image.id !== imageId),
                  })))}
              />
            </div>
            <div className="product-form-wide">
              <Suspense fallback={<p className="dashboard-message">Loading map…</p>}>
                <CoordinatePicker
                  label="Farm pickup location"
                  latitude={profileForm.latitude}
                  longitude={profileForm.longitude}
                  onChange={(latitude, longitude) => setProfileForm({ ...profileForm, latitude, longitude })}
                />
              </Suspense>
            </div>
            <button className="button button-dark" type="submit" disabled={profileSaving}>{profileSaving ? "Saving…" : "Save profile"} <Check size={15} /></button>
          </form>
        )}
      </section>
    </div>
  );
}

function MetricCard({ title, value, detail, currency = false }) {
  return (
    <article className="farmer-metric-card">
      <span>{title}</span>
      <strong>{value == null ? "—" : `${currency ? "₹" : ""}${Number(value).toLocaleString("en-IN")}`}</strong>
      <small>{detail}</small>
    </article>
  );
}

function RevenueChart({ title, points }) {
  const maxRevenue = Math.max(1, ...points.map((point) => Number(point.revenue)));
  return (
    <article className="farmer-chart-card">
      <h3>{title}</h3>
      {!points.length ? <p className="dashboard-message">No completed sales to chart yet.</p> : (
        <div className="revenue-chart" role="img" aria-label={`${title} revenue chart`}>
          {points.map((point, index) => {
            const revenue = Number(point.revenue);
            return (
              <div className="revenue-chart-column" key={`${point.label}-${index}`} title={`${point.label}: ₹${revenue.toLocaleString("en-IN")}`}>
                <span>{revenue ? `₹${revenue.toLocaleString("en-IN")}` : "—"}</span>
                <div className="revenue-chart-track"><i style={{ height: `${Math.max(3, (revenue / maxRevenue) * 100)}%` }} /></div>
                <small>{point.label}</small>
              </div>
            );
          })}
        </div>
      )}
    </article>
  );
}

function TopCropChart({ crops }) {
  const maxRevenue = Math.max(1, ...crops.map((crop) => Number(crop.revenue)));
  return (
    <article className="farmer-chart-card">
      <h3>Top selling produce</h3>
      {!crops.length ? <p className="dashboard-message">Completed sales will be ranked here.</p> : (
        <div className="top-crops-chart">
          {crops.map((crop) => (
            <div className="top-crop-row" key={crop.name}>
              <div><strong>{crop.name}</strong><span>₹{Number(crop.revenue).toLocaleString("en-IN")}</span></div>
              <i style={{ width: `${Math.max(3, (Number(crop.revenue) / maxRevenue) * 100)}%` }} />
            </div>
          ))}
        </div>
      )}
    </article>
  );
}

function ConsumerOrders() {
  const [orders, setOrders] = useState([]);
  const [notifications, setNotifications] = useState([]);
  const [selectedOrder, setSelectedOrder] = useState(null);
  const [details, setDetails] = useState(null);
  const [message, setMessage] = useState("");
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let active = true;
    const refresh = async () => {
      try {
        const [orderResponse, notificationResponse] = await Promise.all([ordersApi.mine(), notificationsApi.list()]);
        if (!active) return;
        setMessage("");
        setOrders(orderResponse.data);
        setNotifications(notificationResponse.data);
        if (selectedOrder) {
          const detailResponse = await ordersApi.details(selectedOrder);
          if (active) setDetails(detailResponse.data);
        }
      } catch {
        if (active) setMessage("Couldn’t refresh your orders. Please try again.");
      } finally {
        if (active) setLoading(false);
      }
    };
    refresh();
    const interval = window.setInterval(refresh, 10000);
    return () => {
      active = false;
      window.clearInterval(interval);
    };
  }, [selectedOrder]);

  const toggleOrderDetails = async (orderId) => {
    if (selectedOrder === orderId) {
      setSelectedOrder(null);
      setDetails(null);
      return;
    }
    setSelectedOrder(orderId);
    setDetails(null);
    try {
      const { data } = await ordersApi.details(orderId);
      setDetails(data);
    } catch {
      setMessage("Couldn’t load tracking details for this order.");
    }
  };

  const markNotificationRead = async (notification) => {
    try {
      await notificationsApi.markRead(notification.id);
      setNotifications((current) => current.map((item) => item.id === notification.id ? { ...item, read: true } : item));
    } catch {
      setMessage("Couldn’t mark the notification as read.");
    }
  };

  const orderIds = new Set(orders.map((order) => order.id));
  const isActiveDeliveryCode = (notification) => {
    const createdAt = Date.parse(notification.createdAt);
    return orderIds.has(notification.orderId)
      && Boolean(deliveryCodeFromNotification(notification))
      && Number.isFinite(createdAt)
      && Date.now() - createdAt < 24 * 60 * 60 * 1000;
  };
  const visibleNotifications = [
    ...notifications.filter(isActiveDeliveryCode),
    ...notifications.filter((notification) => !isActiveDeliveryCode(notification)),
  ].slice(0, 10);

  if (loading) return <p className="dashboard-message">Loading your orders…</p>;
  if (message) return <p className="dashboard-message dashboard-error">{message}</p>;
  if (!orders.length) {
    return <div className="portal-empty"><Sprout size={24} /><strong>No orders in the last 30 days.</strong><span>Shop fresh produce from local farms.</span><Link to="/#shop" className="button button-dark">Explore the harvest <ArrowRight size={16} /></Link></div>;
  }
  return (
    <section className="dashboard-panel">
      <div className="admin-section-heading"><div><p className="eyebrow">LAST 30 DAYS</p><h2>Recent orders</h2></div></div>
      <div className="dashboard-list">
        {orders.map((order) => (
          <article className="consumer-order-card" key={order.id}>
            <div className="consumer-order-summary">
              <div><strong>{order.orderNumber || `Order ${order.id}`}</strong><span>{new Date(order.orderedAt).toLocaleString()} · {order.paymentMethod} · Delivery {order.scheduledDeliveryDate} ({deliveryTimeLabels[order.deliveryTimeSlot]})</span></div>
              <span className={`order-status-pill status-${order.status.toLowerCase()}`}>{order.status.replaceAll("_", " ")}</span>
              <strong>₹{order.totalAmount}</strong>
              <button className="text-button" onClick={() => toggleOrderDetails(order.id)}>{selectedOrder === order.id ? "Hide tracking" : "Track order"}</button>
            </div>
            {selectedOrder === order.id && (
              <div className="consumer-tracking">
                {!details ? <p className="dashboard-message">Loading tracking…</p> : (
                  <>
                    <div className="consumer-tracking-items">
                      {details.items.map((item, index) => (
                        <article key={`${item.productName}-${index}`}>
                          <strong>{item.productName} × {item.quantity} {item.unit}</strong>
                          <span>{item.status.replaceAll("_", " ")} · ₹{item.totalPrice}</span>
                          {item.deliveryPartnerName && <small><Truck size={14} /> {item.deliveryPartnerName}{item.deliveryPartnerPhone ? ` · ${item.deliveryPartnerPhone}` : ""}</small>}
                          {item.trackingNumber && <small><Truck size={14} /> {item.courierPartner} · {item.trackingNumber}{item.expectedDeliveryDate ? ` · Expected ${item.expectedDeliveryDate}` : ""}</small>}
                          {item.status === "DELIVERED" && (
                            <ReviewEditor
                              item={item}
                              onSaved={(review) => setDetails((current) => ({
                                ...current,
                                items: current.items.map((currentItem) => currentItem.farmId === item.farmId
                                  ? { ...currentItem, reviewRating: review.rating, reviewText: review.reviewText }
                                  : currentItem),
                              }))}
                            />
                          )}
                        </article>
                      ))}
                    </div>
                    <ol className="tracking-timeline">
                      {details.tracking.map((event, index) => (
                        <li key={`${event.timestamp}-${index}`}><strong>{event.status.replaceAll("_", " ")}</strong><span>{event.remarks}</span><small>{new Date(event.timestamp).toLocaleString()}</small></li>
                      ))}
                    </ol>
                    <Suspense fallback={<p className="dashboard-message">Loading live map…</p>}>
                      <LiveOrderTracking orderId={selectedOrder} />
                    </Suspense>
                  </>
                )}
              </div>
            )}
          </article>
        ))}
      </div>
      <div className="consumer-notifications">
        <div className="admin-section-heading"><div><p className="eyebrow">ORDER UPDATES</p><h2><Bell size={20} /> Notifications</h2></div></div>
        {!visibleNotifications.length ? <p className="dashboard-message">No order notifications yet.</p> : visibleNotifications.map((notification) => {
          const deliveryCode = isActiveDeliveryCode(notification) ? deliveryCodeFromNotification(notification) : null;
          const order = orders.find((item) => item.id === notification.orderId);
          return (
            <article className={`dashboard-row${notification.read ? "" : " notification-unread"}`} key={notification.id}>
              <div>
                <strong>{deliveryCode ? `Delivery code${order ? ` · ${order.orderNumber}` : ""}` : notification.title}</strong>
                <span>{deliveryCode ? `Share ${deliveryCode} with your delivery partner to confirm delivery.` : notification.message}</span>
                <small>{new Date(notification.createdAt).toLocaleString()}</small>
              </div>
              {!notification.read && <button className="text-button" onClick={() => markNotificationRead(notification)}>Mark read</button>}
            </article>
          );
        })}
        <p className="order-refresh-note">Order and notification updates refresh every 10 seconds.</p>
      </div>
    </section>
  );
}

function ReviewEditor({ item, onSaved }) {
  const [rating, setRating] = useState(item.reviewRating || 5);
  const [reviewText, setReviewText] = useState(item.reviewText || "");
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState("");

  const submit = async (event) => {
    event.preventDefault();
    setSaving(true);
    setMessage("");
    try {
      const { data } = await reviewsApi.submit({
        farmId: item.farmId,
        rating: Number(rating),
        reviewText,
      });
      onSaved(data);
      setMessage("Review saved. Thank you for supporting this farm.");
    } catch (error) {
      setMessage(error.response?.data?.message || "Couldn’t save your review.");
    } finally {
      setSaving(false);
    }
  };

  return (
    <form className="review-editor" onSubmit={submit}>
      <label>Rate {item.farmName}
        <select value={rating} onChange={(event) => setRating(event.target.value)}>
          <option value="5">5 stars</option><option value="4">4 stars</option>
          <option value="3">3 stars</option><option value="2">2 stars</option><option value="1">1 star</option>
        </select>
      </label>
      <label>Your review<textarea maxLength="1200" value={reviewText} onChange={(event) => setReviewText(event.target.value)} placeholder="Share a helpful note about your experience." /></label>
      <button className="button button-dark" type="submit" disabled={saving}>{saving ? "Saving…" : item.reviewRating ? "Update review" : "Submit review"}</button>
      {message && <span className={message.startsWith("Couldn’t") ? "dashboard-error" : ""}>{message}</span>}
    </form>
  );
}

function AdminOrders() {
  const [orders, setOrders] = useState([]);
  const [message, setMessage] = useState("");
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let active = true;
    const refresh = () => ordersApi.adminOrders()
      .then(({ data }) => {
        if (active) setOrders(data);
      })
      .catch(() => {
        if (active) setMessage("Couldn’t load marketplace orders. Please try again.");
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    refresh();
    const interval = window.setInterval(refresh, 10000);
    return () => {
      active = false;
      window.clearInterval(interval);
    };
  }, []);

  return (
    <section className="admin-approvals admin-orders-panel">
      <div className="admin-section-heading"><div><p className="eyebrow">MARKETPLACE OPERATIONS</p><h2>All orders</h2></div></div>
      {loading ? <p className="dashboard-message">Loading orders…</p> : message ? <p className="dashboard-message dashboard-error">{message}</p> : !orders.length ? (
        <p className="dashboard-message">No marketplace orders yet.</p>
      ) : (
        <div className="dashboard-order-list">
          {orders.map((order, index) => (
            <article className="dashboard-order-card" key={`${order.orderId}-${index}`}>
              <div className="dashboard-order-heading">
                <div><strong>{order.orderNumber}</strong><span>{new Date(order.orderedAt).toLocaleString()} · {order.consumerName} · Delivery {order.scheduledDeliveryDate} ({deliveryTimeLabels[order.deliveryTimeSlot]})</span></div>
                <span className={`order-status-pill status-${order.itemStatus.toLowerCase()}`}>{order.itemStatus.replaceAll("_", " ")}</span>
              </div>
              <div className="dashboard-order-details">
                <div><strong>{order.productName} × {order.quantity}</strong><span>₹{order.itemTotal} · {order.paymentMethod} / {order.itemPaymentStatus}</span></div>
                <div><strong>{order.consumerPhone || "No phone provided"}</strong><small>{order.deliveryAddress}</small></div>
                <div><strong>Order total ₹{order.totalAmount}</strong><span>Order payment: {order.paymentStatus}</span></div>
              </div>
              {order.trackingNumber && <p className="dashboard-message"><Truck size={14} /> {order.courierPartner} · {order.trackingNumber}</p>}
              {order.deliveryPartnerName && <p className="dashboard-message">Delivery partner: {order.deliveryPartnerName}</p>}
            </article>
          ))}
        </div>
      )}
    </section>
  );
}

function AdminApplications() {
  const [applications, setApplications] = useState([]);
  const [message, setMessage] = useState("");
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    authApi.pendingFarmers()
      .then(({ data }) => setApplications(data))
      .catch(() => setMessage("Couldn’t load applications. Check that the API is running and try again."))
      .finally(() => setLoading(false));
  }, []);

  const approve = async (id) => {
    setMessage("");
    try {
      const { data } = await authApi.approveFarmer(id);
      setApplications((current) => current.filter((application) => application.id !== data.id));
    } catch (error) {
      setMessage(error.response?.data?.message || "Approval failed. Please try again.");
    }
  };

  if (loading) return <p className="dashboard-message">Loading applications…</p>;
  if (message) return <p className="dashboard-message dashboard-error">{message}</p>;
  if (!applications.length) return <p className="dashboard-message">No pending applications right now.</p>;

  return (
    <div className="approval-list">
      {applications.map((application) => (
        <article className="approval-row" key={application.id}>
          <div><strong>{application.farmName}</strong><span>{application.farmerName} · {application.district}, {application.state}</span><small>Aadhaar ending {application.maskedAadhaar.slice(-4)}</small></div>
          <button className="button button-dark" onClick={() => approve(application.id)}>Approve <BadgeCheck size={15} /></button>
        </article>
      ))}
    </div>
  );
}

function DeliveryPartnerApplications() {
  const [applications, setApplications] = useState([]);
  const [message, setMessage] = useState("");
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    authApi.pendingDeliveryPartners()
      .then(({ data }) => setApplications(data))
      .catch(() => setMessage("Couldn’t load delivery partner applications. Please try again."))
      .finally(() => setLoading(false));
  }, []);

  const approve = async (id) => {
    setMessage("");
    try {
      await authApi.approveDeliveryPartner(id);
      setApplications((current) => current.filter((application) => application.id !== id));
    } catch (error) {
      setMessage(error.response?.data?.message || "Approval failed. Please try again.");
    }
  };

  if (loading) return <p className="dashboard-message">Loading delivery partner applications…</p>;
  if (message) return <p className="dashboard-message dashboard-error">{message}</p>;
  if (!applications.length) return <p className="dashboard-message">No pending delivery partner applications.</p>;

  return (
    <div className="approval-list">
      {applications.map((application) => (
        <article className="approval-row" key={application.id}>
          <div><strong>{application.name}</strong><span>{application.email} · {application.phone}</span></div>
          <button className="button button-dark" onClick={() => approve(application.id)}>Approve <BadgeCheck size={15} /></button>
        </article>
      ))}
    </div>
  );
}
