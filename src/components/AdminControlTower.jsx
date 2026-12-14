import { useCallback, useEffect, useMemo, useState } from "react";
import { adminApi } from "../api/client.js";
import GoogleMapsView from "./GoogleMapsView.jsx";
import useOrderWebSocket from "../hooks/useOrderWebSocket.js";

export default function AdminControlTower() {
  const [snapshot, setSnapshot] = useState({ partners: [], activeOrders: [] });
  const [message, setMessage] = useState("");

  const reload = useCallback(async () => {
    try {
      const { data } = await adminApi.controlTower();
      setSnapshot(data);
      setMessage("");
    } catch (error) {
      setMessage(error.response?.data?.message || "Could not load the live control tower.");
    }
  }, []);

  const onEvent = useCallback(() => { void reload(); }, [reload]);
  const { connected } = useOrderWebSocket({ onEvent });

  useEffect(() => {
    void reload();
    const refresh = window.setInterval(() => { void reload(); }, 15000);
    return () => window.clearInterval(refresh);
  }, [reload]);

  const mapMarkers = useMemo(() => [
    ...snapshot.partners.flatMap((partner) => partner.latitude != null && partner.longitude != null ? [{
      id: `rider-${partner.partnerId}`,
      position: [partner.latitude, partner.longitude],
      title: partner.name,
      label: "R",
      color: "#3b6684",
      scale: 13,
    }] : []),
    ...snapshot.activeOrders.flatMap((order) => [
      ...(order.farmLatitude != null && order.farmLongitude != null ? [{
        id: `farm-${order.farmerOrderId}`,
        position: [order.farmLatitude, order.farmLongitude],
        title: order.farmName,
        label: "F",
        color: "#718d61",
      }] : []),
      ...(order.deliveryLatitude != null && order.deliveryLongitude != null ? [{
        id: `home-${order.farmerOrderId}`,
        position: [order.deliveryLatitude, order.deliveryLongitude],
        title: "Delivery address",
        label: "H",
        color: "#b85b4e",
      }] : []),
    ]),
  ], [snapshot]);
  const mapPaths = useMemo(() => snapshot.activeOrders.flatMap((order) =>
    order.farmLatitude != null && order.farmLongitude != null
      && order.deliveryLatitude != null && order.deliveryLongitude != null
      ? [{
        id: `route-${order.farmerOrderId}`,
        positions: [[order.farmLatitude, order.farmLongitude], [order.deliveryLatitude, order.deliveryLongitude]],
        color: order.status === "SEARCHING_RIDER" ? "#b47a3c" : "#547357",
        weight: 2,
        opacity: 0.75,
      }]
      : []), [snapshot]);

  return (
    <section className="dashboard-panel admin-control-tower">
      <div className="admin-section-heading">
        <div><p className="eyebrow">LIVE OPERATIONS</p><h2>Delivery control tower</h2></div>
        <span className="realtime-connection"><i className={connected ? "connected" : ""} />{connected ? "Live" : "Reconnecting…"}</span>
      </div>
      {message && <p className="dashboard-message dashboard-error">{message}</p>}
      <div className="tower-summary">
        <span>{snapshot.partners.length} online / active partners</span>
        <span>{snapshot.activeOrders.length} active orders</span>
        <button type="button" className="text-button" onClick={() => void reload()}>Refresh</button>
      </div>
      <GoogleMapsView
        className="control-tower-map"
        markers={mapMarkers}
        paths={mapPaths}
        fitBoundsOnUpdate
      />
      <div className="tower-partners">
        <h3>Partners</h3>
        {!snapshot.partners.length ? <p className="dashboard-message">No online riders with active or recent locations.</p> : (
          snapshot.partners.map((partner) => (
            <article key={partner.partnerId}>
              <div><strong>{partner.name}</strong><span>{partner.tripStatus.replaceAll("_", " ")} · {partner.vehicleType || "Vehicle not set"}</span><small>{partner.vehicleRegistration || "Registration not set"}</small></div>
              <span className={`tower-status tower-status-${partner.tripStatus.toLowerCase()}`}>{partner.onlineStatus}</span>
            </article>
          ))
        )}
      </div>
      <div className="tower-orders">
        <h3>Active orders</h3>
        {!snapshot.activeOrders.length ? <p className="dashboard-message">No deliveries are active right now.</p> : (
          snapshot.activeOrders.map((order) => {
            return (
              <article key={order.farmerOrderId}>
                <div className="tower-order-top">
                  <div><strong>{order.orderNumber}</strong><span>{order.farmName} · {order.status.replaceAll("_", " ")}</span></div>
                  {order.etaMinutes != null && <small>ETA {order.etaMinutes} min</small>}
                </div>
                {order.partnerName && <small>Partner: {order.partnerName}{order.partnerPhone ? ` · ${order.partnerPhone}` : ""}</small>}
              </article>
            );
          })
        )}
      </div>
      <p className="map-legend"><span>F</span> Pickup <span>R</span> Rider <span>H</span> Delivery</p>
    </section>
  );
}
