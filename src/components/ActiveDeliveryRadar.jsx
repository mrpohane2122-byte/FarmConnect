import { useCallback, useEffect, useRef, useState } from "react";
import { BadgeCheck, CircleDollarSign, Clock3, MapPin, Phone, Truck } from "lucide-react";
import { deliveryApi, ordersApi } from "../api/client.js";
import GoogleMapsView from "./GoogleMapsView.jsx";
import useOrderWebSocket from "../hooks/useOrderWebSocket.js";

const nextDeliveryStage = {
  RIDER_ASSIGNED: ["ARRIVED_AT_FARM", "Mark arrived at farm"],
  ARRIVED_AT_FARM: ["PICKED_UP", "Confirm pickup"],
  PICKED_UP: ["OUT_FOR_DELIVERY", "Start delivery"],
  OUT_FOR_DELIVERY: ["ARRIVED_AT_CUSTOMER", "Mark arrived at customer"],
  ARRIVED_AT_CUSTOMER: ["DELIVERED", "Complete delivery"],
};

function countdown(expiresAt, now) {
  return Math.max(0, Math.ceil((new Date(expiresAt).getTime() - now) / 1000));
}

export default function ActiveDeliveryRadar() {
  const [profile, setProfile] = useState(null);
  const [vehicle, setVehicle] = useState({ vehicleType: "", vehicleRegistration: "" });
  const [offers, setOffers] = useState([]);
  const [jobs, setJobs] = useState([]);
  const [earnings, setEarnings] = useState(null);
  const [now, setNow] = useState(Date.now());
  const [otpJob, setOtpJob] = useState(null);
  const [otp, setOtp] = useState("");
  const [codCollected, setCodCollected] = useState(false);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState("");
  const [message, setMessage] = useState("");
  const [locationMessage, setLocationMessage] = useState("");
  const [locationReady, setLocationReady] = useState(false);
  const [liveCoordinates, setLiveCoordinates] = useState(null);
  const latestLocation = useRef(null);
  const activeDelivery = jobs.some((job) => job.status !== "DELIVERED");
  const shouldTrack = profile?.onlineStatus === "ONLINE" || activeDelivery;

  const reload = useCallback(async () => {
    const [profileResponse, offerResponse, jobsResponse, earningsResponse] = await Promise.all([
      deliveryApi.profile(),
      deliveryApi.offers(),
      ordersApi.deliveryPartnerJobs(),
      deliveryApi.earnings(),
    ]);
    setProfile(profileResponse.data);
    setVehicle({
      vehicleType: profileResponse.data.vehicleType || "",
      vehicleRegistration: profileResponse.data.vehicleRegistration || "",
    });
    setOffers(offerResponse.data);
    setJobs(jobsResponse.data);
    setEarnings(earningsResponse.data);
  }, []);

  const handleOffer = useCallback((offer) => {
    setOffers((current) => current.some((item) => item.offerId === offer.offerId)
      ? current
      : [...current, offer]);
    if ("Notification" in window && Notification.permission === "granted" && document.hidden) {
      new Notification("Nearby pickup request", { body: offer.message || `${offer.distanceKm} km away · ₹${offer.estimatedEarning}` });
    }
  }, []);
  const { connected, publishLocation } = useOrderWebSocket({ onOffer: handleOffer });

  useEffect(() => {
    let active = true;
    const refresh = () => reload()
      .catch((error) => {
        if (active) setMessage(error.response?.data?.message || "Could not load delivery partner tools.");
      })
      .finally(() => { if (active) setLoading(false); });
    void refresh();
    const interval = window.setInterval(() => { void refresh(); }, 15000);
    const clock = window.setInterval(() => setNow(Date.now()), 1000);
    return () => {
      active = false;
      window.clearInterval(interval);
      window.clearInterval(clock);
    };
  }, [reload]);

  useEffect(() => {
    if (!shouldTrack) return undefined;
    setLocationReady(false);
    if (!navigator.geolocation) {
      setLocationMessage("Location access is not available in this browser.");
      return undefined;
    }
    setLocationMessage("Waiting for location permission…");
    const watchId = navigator.geolocation.watchPosition(
      ({ coords }) => {
        latestLocation.current = {
          latitude: coords.latitude,
          longitude: coords.longitude,
          heading: coords.heading,
          speedMps: coords.speed,
        };
        setLiveCoordinates([coords.latitude, coords.longitude]);
        setLocationReady(true);
        setLocationMessage("");
      },
      () => {
        setLocationReady(false);
        setLocationMessage("Location unavailable. Enable location permissions to receive nearby offers and share your route.");
      },
      { enableHighAccuracy: true, maximumAge: 0, timeout: 15000 },
    );
    const interval = window.setInterval(() => {
      if (latestLocation.current && publishLocation(latestLocation.current)) {
        setLocationMessage("");
      }
    }, 4000);
    return () => {
      navigator.geolocation.clearWatch(watchId);
      window.clearInterval(interval);
    };
  }, [shouldTrack, publishLocation]);

  useEffect(() => {
    const expired = offers.filter((offer) => countdown(offer.expiresAt, now) === 0);
    if (expired.length) {
      setOffers((current) => current.filter((offer) => countdown(offer.expiresAt, now) > 0));
      void deliveryApi.offers()
        .then(({ data }) => setOffers(data))
        .catch((error) => setMessage(error.response?.data?.message || "Could not refresh pickup offers."));
    }
  }, [now, offers]);

  const setOnline = async () => {
    setBusy("availability");
    setMessage("");
    try {
      const { data } = await deliveryApi.setAvailability(profile.onlineStatus !== "ONLINE");
      setProfile(data);
    } catch (error) {
      setMessage(error.response?.data?.message || "Could not update availability.");
    } finally {
      setBusy("");
    }
  };

  const saveVehicle = async (event) => {
    event.preventDefault();
    setBusy("profile");
    setMessage("");
    try {
      const { data } = await deliveryApi.updateProfile(vehicle);
      setProfile(data);
      setMessage("Vehicle details saved.");
    } catch (error) {
      setMessage(error.response?.data?.message || "Could not save vehicle details.");
    } finally {
      setBusy("");
    }
  };

  const respondToOffer = async (offer, accept) => {
    setBusy(offer.offerId);
    setMessage("");
    try {
      if (accept) await deliveryApi.acceptOffer(offer.offerId);
      else await deliveryApi.rejectOffer(offer.offerId);
      setOffers((current) => current.filter((item) => item.offerId !== offer.offerId));
      await reload();
    } catch (error) {
      setMessage(error.response?.data?.message || "This pickup offer is no longer available.");
      await reload();
    } finally {
      setBusy("");
    }
  };

  const advanceJob = async (job, status, code = "", cashCollected = false) => {
    setBusy(job.farmerOrderId);
    setMessage("");
    try {
      await deliveryApi.updateStatus(job.farmerOrderId, {
        status,
        otp: code || null,
        codCollected: cashCollected,
      });
      setOtpJob(null);
      setOtp("");
      setCodCollected(false);
      await reload();
    } catch (error) {
      setMessage(error.response?.data?.message || "Could not update this delivery.");
    } finally {
      setBusy("");
    }
  };

  const openNextStage = (job) => {
    const [status] = nextDeliveryStage[job.status] || [];
    if (!status) return;
    if (status === "PICKED_UP" || status === "DELIVERED") {
      setOtpJob({ job, status });
      return;
    }
    void advanceJob(job, status);
  };

  const activeJobs = jobs.filter((job) => job.status !== "DELIVERED");

  if (loading) return <p className="dashboard-message">Loading delivery partner tools…</p>;

  return (
    <div className="dashboard-workspace">
      {message && <p className="dashboard-message dashboard-error">{message}</p>}
      <section className="delivery-presence-panel">
        <div>
          <p className="eyebrow">PARTNER AVAILABILITY</p>
          <h2>{profile?.onlineStatus === "ONLINE" ? "You’re online for pickups" : "You’re offline"}</h2>
          <span className="realtime-connection"><i className={connected ? "connected" : ""} />{connected ? "Live connection" : "Reconnecting…"}</span>
        </div>
        <button
          type="button"
          className={`availability-toggle${profile?.onlineStatus === "ONLINE" ? " is-online" : ""}`}
          onClick={() => void setOnline()}
          disabled={busy === "availability"}
          aria-pressed={profile?.onlineStatus === "ONLINE"}
        >
          {busy === "availability" ? "Updating…" : profile?.onlineStatus === "ONLINE" ? "Go offline" : "Go online"}
        </button>
      </section>

      <section className="delivery-earnings-grid">
        <article><span>Delivery earnings today</span><strong>₹{Number(earnings?.earningsToday || 0).toLocaleString("en-IN")}</strong></article>
        <article><span>COD cash collected today</span><strong>₹{Number(earnings?.codCollectedToday || 0).toLocaleString("en-IN")}</strong><small>Cash to settle</small></article>
        <article><span>Completed deliveries</span><strong>{earnings?.completedDeliveries || 0}</strong><small>Total earnings ₹{Number(earnings?.totalEarnings || 0).toLocaleString("en-IN")}</small></article>
      </section>

      <section className="dashboard-panel">
        <div className="admin-section-heading"><div><p className="eyebrow">VEHICLE DETAILS</p><h2>Your delivery profile</h2></div></div>
        <form className="product-form" onSubmit={saveVehicle}>
          <label>Vehicle type<input required maxLength="40" value={vehicle.vehicleType} onChange={(event) => setVehicle({ ...vehicle, vehicleType: event.target.value })} placeholder="Motorcycle, bicycle…" /></label>
          <label>Registration number<input required maxLength="32" value={vehicle.vehicleRegistration} onChange={(event) => setVehicle({ ...vehicle, vehicleRegistration: event.target.value })} placeholder="Vehicle registration" /></label>
          <button type="submit" className="button button-dark" disabled={busy === "profile"}>{busy === "profile" ? "Saving…" : "Save vehicle details"} <BadgeCheck size={15} /></button>
        </form>
      </section>

      <section className="dashboard-panel">
        <div className="admin-section-heading"><div><p className="eyebrow">30-SECOND ACCEPTANCE WINDOW</p><h2>Nearby pickup requests</h2></div></div>
        {!offers.length ? <p className="dashboard-message">{profile?.onlineStatus === "ONLINE" ? "Waiting for a nearby farm pickup request…" : "Go online to receive nearby pickup requests."}</p> : (
          <div className="dashboard-order-list">
            {offers.map((offer) => (
              <article className="dashboard-order-card" key={offer.offerId}>
                <div className="dashboard-order-heading"><div><strong>Order {offer.orderNumber}</strong><span><MapPin size={13} /> {offer.distanceKm} km away · {countdown(offer.expiresAt, now)} sec</span></div><span className="order-status-pill">₹{offer.estimatedEarning} fee</span></div>
                <div className="dashboard-order-details"><div><strong>{offer.productName} × {offer.quantity} {offer.unit}</strong><span>{offer.farmName}</span><small>{offer.pickupAddress}</small></div><div><strong>COD ₹{offer.codAmount}</strong><span>Customer details are shared after acceptance.</span></div></div>
                <div className="dashboard-order-actions">
                  <button type="button" className="button button-dark" disabled={busy === offer.offerId || countdown(offer.expiresAt, now) === 0} onClick={() => void respondToOffer(offer, true)}>
                    Accept pickup <CheckIcon />
                  </button>
                  <button type="button" className="text-button" disabled={busy === offer.offerId} onClick={() => void respondToOffer(offer, false)}>Decline</button>
                </div>
              </article>
            ))}
          </div>
        )}
      </section>

      <section className="dashboard-panel">
        <div className="admin-section-heading"><div><p className="eyebrow">ACTIVE ROUTE</p><h2>Your deliveries</h2></div></div>
        {activeJobs.length === 0 ? <p className="dashboard-message">Accepted deliveries and their pickup details will appear here.</p> : (
          <div className="dashboard-order-list">
            {activeJobs.map((job) => {
              const next = nextDeliveryStage[job.status];
              return (
                <article className="dashboard-order-card" key={job.farmerOrderId}>
                  <div className="dashboard-order-heading"><div><strong>Order {job.orderNumber}</strong><span><Clock3 size={13} /> {job.scheduledDeliveryDate} · {job.deliveryTimeSlot}</span></div><span className="order-status-pill">{job.status.replaceAll("_", " ")}</span></div>
                  <div className="dashboard-order-details">
                    <div><strong>{job.productName} × {job.quantity} {job.unit}</strong><span>{job.farmName}</span><small>Pickup: {job.pickupAddress}</small></div>
                    <div><strong>{job.consumerName} · {job.consumerPhone || "No phone provided"}</strong><span>{job.deliveryAddress}</span><small>COD to collect: ₹{job.codAmount}</small></div>
                  </div>
                  <div className="dashboard-order-actions">
                    {next && <button type="button" className="button button-dark" disabled={busy === job.farmerOrderId} onClick={() => openNextStage(job)}>{next[1]} <Truck size={15} /></button>}
                    {job.consumerPhone && <a className="text-button" href={`tel:${job.consumerPhone.replace(/[^\d+]/g, "")}`}><Phone size={14} /> Call customer</a>}
                    <a className="text-button" href={`https://www.google.com/maps/dir/?api=1&destination=${encodeURIComponent(job.status === "RIDER_ASSIGNED" || job.status === "ARRIVED_AT_FARM" ? job.pickupAddress : job.deliveryAddress)}`} target="_blank" rel="noreferrer">Navigate</a>
                  </div>
                  {job.status === "OUT_FOR_DELIVERY" && <p className="dashboard-message"><CircleDollarSign size={14} /> Collect ₹{job.codAmount} cash at delivery.</p>}
                </article>
              );
            })}
          </div>
        )}
      </section>

      {shouldTrack && <p className={`dashboard-message${locationMessage ? " dashboard-error" : ""}`}>
        {locationMessage || (!locationReady
          ? "Waiting for a GPS fix. Nearby offers are sent only after your location is available."
          : !connected
            ? "GPS is available, but the live connection is reconnecting. Offers need a recent location update."
            : "GPS is active. Your location is shared only while online or on an active delivery.")}
      </p>}
      {shouldTrack && (
        <section className="dashboard-panel">
          <div className="admin-section-heading"><div><p className="eyebrow">YOUR LIVE GPS</p><h2>Current delivery-partner location</h2></div></div>
          <GoogleMapsView
            className="rider-location-map"
            center={liveCoordinates || [18.5204, 73.8567]}
            zoom={15}
            followCenter
            markers={liveCoordinates ? [{
              id: "current-rider",
              position: liveCoordinates,
              title: "Your current location",
              label: "You",
              color: "#3b6684",
              scale: 13,
            }] : []}
          />
        </section>
      )}

      {otpJob && (
        <div className="modal-backdrop" role="presentation" onMouseDown={(event) => {
          if (event.target === event.currentTarget) setOtpJob(null);
        }}>
          <form className="otp-modal" onSubmit={(event) => {
            event.preventDefault();
            void advanceJob(otpJob.job, otpJob.status, otp, codCollected);
          }}>
            <p className="eyebrow">{otpJob.status === "PICKED_UP" ? "FARM PICKUP" : "CUSTOMER DELIVERY"}</p>
            <h2>Verify the 4-digit code</h2>
            <p>Ask {otpJob.status === "PICKED_UP" ? "the farmer" : "the customer"} to share the code from their order updates.</p>
            <label>One-time code<input required inputMode="numeric" pattern="[0-9]{4}" maxLength="4" value={otp} onChange={(event) => setOtp(event.target.value.replace(/\D/g, "").slice(0, 4))} /></label>
            {otpJob.status === "DELIVERED" && (
              <label className="cod-confirmation"><input type="checkbox" checked={codCollected} onChange={(event) => setCodCollected(event.target.checked)} /> I confirm COD cash has been collected.</label>
            )}
            <div className="dashboard-order-actions">
              <button type="submit" className="button button-dark" disabled={busy === otpJob.job.farmerOrderId || (otpJob.status === "DELIVERED" && !codCollected)}>
                {busy === otpJob.job.farmerOrderId ? "Verifying…" : "Verify and continue"}
              </button>
              <button type="button" className="text-button" onClick={() => setOtpJob(null)}>Cancel</button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}

function CheckIcon() {
  return <BadgeCheck size={15} />;
}
