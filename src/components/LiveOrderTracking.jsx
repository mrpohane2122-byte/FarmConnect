import { useCallback, useEffect, useState } from "react";
import { MapPin, Phone, Truck } from "lucide-react";
import { ordersApi } from "../api/client.js";
import GoogleMapsView from "./GoogleMapsView.jsx";
import useOrderWebSocket from "../hooks/useOrderWebSocket.js";

function orderStep(status) {
  if (status === "DELIVERED") return 5;
  if (status === "ARRIVED_AT_CUSTOMER") return 4;
  if (["PICKED_UP", "OUT_FOR_DELIVERY"].includes(status)) return 3;
  if (status === "ARRIVED_AT_FARM") return 2;
  if (status === "RIDER_ASSIGNED") return 1;
  if (status === "SEARCHING_RIDER") return 0;
  return -1;
}

export default function LiveOrderTracking({ orderId }) {
  const [tracking, setTracking] = useState(null);
  const [message, setMessage] = useState("");
  const [etaUpdatedAt, setEtaUpdatedAt] = useState(Date.now());
  const [clock, setClock] = useState(Date.now());

  const reload = useCallback(async () => {
    try {
      const { data } = await ordersApi.tracking(orderId);
      setTracking(data);
      setMessage("");
      setEtaUpdatedAt(Date.now());
    } catch (error) {
      setMessage(error.response?.data?.message || "Live tracking is not available yet.");
    }
  }, [orderId]);

  const handleEvent = useCallback(() => { void reload(); }, [reload]);
  const handleLocation = useCallback((event) => {
    setTracking((current) => {
      if (!current) return current;
      return {
        ...current,
        items: current.items.map((item) => item.farmerOrderId === event.farmerOrderId
          ? {
            ...item,
            riderLatitude: event.latitude,
            riderLongitude: event.longitude,
            etaMinutes: event.etaMinutes,
          }
          : item),
      };
    });
    setEtaUpdatedAt(Date.now());
  }, []);

  useOrderWebSocket({ orderId, onEvent: handleEvent, onLocation: handleLocation });

  useEffect(() => {
    void reload();
    const timer = window.setInterval(() => setClock(Date.now()), 15000);
    return () => window.clearInterval(timer);
  }, [reload]);

  if (message && !tracking) return <p className="dashboard-message">{message}</p>;
  if (!tracking) return <p className="dashboard-message">Loading live tracking…</p>;

  const liveItems = tracking.items.filter((item) => item.deliveryStatus && item.deliveryStatus !== "DELIVERED");
  const activeRider = liveItems.find((item) => item.riderName);
  const activeStatus = activeRider?.deliveryStatus || tracking.items[0]?.itemStatus || tracking.status;
  const step = orderStep(activeStatus);
  const etaSeconds = activeRider?.etaMinutes == null
    ? null
    : Math.max(0, activeRider.etaMinutes * 60 - Math.floor((clock - etaUpdatedAt) / 1000));
  const etaText = etaSeconds == null
    ? "Calculating ETA…"
    : etaSeconds < 60 ? "Arriving soon" : `${Math.ceil(etaSeconds / 60)} min`;
  const routeOrigin = activeRider?.deliveryStatus === "OUT_FOR_DELIVERY"
    || activeRider?.deliveryStatus === "PICKED_UP"
    || activeRider?.deliveryStatus === "ARRIVED_AT_CUSTOMER"
    ? [activeRider.riderLatitude, activeRider.riderLongitude]
    : [activeRider?.farmLatitude, activeRider?.farmLongitude];
  const routeDestination = [tracking.deliveryLatitude, tracking.deliveryLongitude];
  const route = routeOrigin.every((value) => value != null) && routeDestination.every((value) => value != null)
    ? [routeOrigin, routeDestination]
    : [];
  const mapMarkers = [
    ...tracking.items.flatMap((item) => [
      ...(item.farmLatitude != null && item.farmLongitude != null ? [{
        id: `farm-${item.farmerOrderId}`,
        position: [item.farmLatitude, item.farmLongitude],
        title: item.farmName,
        label: "F",
        color: "#718d61",
      }] : []),
      ...(item.riderLatitude != null && item.riderLongitude != null ? [{
        id: `rider-${item.farmerOrderId}`,
        position: [item.riderLatitude, item.riderLongitude],
        title: item.riderName || "Delivery partner",
        label: "R",
        color: "#3b6684",
        scale: 13,
      }] : []),
    ]),
    ...(tracking.deliveryLatitude != null && tracking.deliveryLongitude != null ? [{
      id: "customer",
      position: [tracking.deliveryLatitude, tracking.deliveryLongitude],
      title: "Delivery address",
      label: "H",
      color: "#b85b4e",
    }] : []),
  ];

  return (
    <section className="live-tracking-panel">
      {message && <p className="dashboard-message">{message}</p>}
      <div className="live-tracking-header">
        <div><p className="eyebrow">LIVE DELIVERY</p><h3>{tracking.orderNumber}</h3></div>
        <strong className="live-eta">{etaText}</strong>
      </div>
      <div className="tracking-stepper">
        {["Finding a rider", "Rider assigned", "At the farm", "On the way", "At your address", "Delivered"].map((label, index) => (
          <div className={index <= step ? "active" : ""} key={label}><i />{label}</div>
        ))}
      </div>
      <GoogleMapsView
        className="live-tracking-map"
        center={routeOrigin.every((value) => value != null) ? routeOrigin : [18.5204, 73.8567]}
        markers={mapMarkers}
        paths={route.length > 0 ? [{ id: "delivery-route", positions: route, color: "#486d4a", weight: 4 }] : []}
        fitBoundsOnUpdate
      />
      <div className="live-tracking-contacts">
        {tracking.items.map((item) => (
          <article key={item.farmerOrderId}>
            <div><MapPin size={15} /><span><strong>{item.farmName}</strong>{item.productName} · {item.deliveryStatus || item.itemStatus}</span></div>
            <div className="live-tracking-actions">
              {item.farmerPhone && <a className="text-button" href={`tel:${item.farmerPhone.replace(/[^\d+]/g, "")}`}><Phone size={14} /> Farmer</a>}
              {item.riderPhone && <a className="text-button" href={`tel:${item.riderPhone.replace(/[^\d+]/g, "")}`}><Truck size={14} /> {item.riderName}</a>}
              {item.etaMinutes != null && item.deliveryStatus !== "DELIVERED" && <small>ETA {etaText}</small>}
            </div>
          </article>
        ))}
      </div>
      <p className="map-legend"><span>F</span> Farm <span>R</span> Delivery partner <span>H</span> Home</p>
    </section>
  );
}
