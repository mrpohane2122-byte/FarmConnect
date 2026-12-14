import { useCallback, useEffect, useRef, useState } from "react";
import { Bell, Check, X } from "lucide-react";
import { notificationsApi } from "../api/client.js";
import useOrderWebSocket from "../hooks/useOrderWebSocket.js";

export default function NotificationBell() {
  const [notifications, setNotifications] = useState([]);
  const [open, setOpen] = useState(false);
  const [toast, setToast] = useState(null);
  const [error, setError] = useState("");
  const [pushEnabled, setPushEnabled] = useState(false);
  const [soundEnabled, setSoundEnabled] = useState(localStorage.getItem("farmconnect-notification-sound") === "on");
  const toastTimer = useRef(null);
  const unread = notifications.filter((notification) => !notification.read).length;

  const reload = useCallback(async () => {
    try {
      const { data } = await notificationsApi.list();
      setNotifications(data);
      setError("");
    } catch {
      setError("Could not load notifications.");
    }
  }, []);

  const handleNotification = useCallback((event) => {
    setToast(event);
    if (toastTimer.current) window.clearTimeout(toastTimer.current);
    toastTimer.current = window.setTimeout(() => setToast(null), 5000);
    void reload();
    if (localStorage.getItem("farmconnect-notification-sound") === "on") playChime();
    if (document.hidden && "Notification" in window && Notification.permission === "granted") {
      new Notification(event.title || "FarmConnect update", { body: event.message || "" });
    }
  }, [reload]);

  useOrderWebSocket({ onNotification: handleNotification });

  useEffect(() => {
    void reload();
    return () => {
      if (toastTimer.current) window.clearTimeout(toastTimer.current);
    };
  }, [reload]);

  const enableBrowserNotifications = async () => {
    if (!("Notification" in window)) {
      setError("Browser notifications are not supported here.");
      return;
    }
    if (!("serviceWorker" in navigator) || !("PushManager" in window)) {
      setError("Background push is not supported in this browser.");
      return;
    }
    try {
      const permission = Notification.permission === "default"
        ? await Notification.requestPermission()
        : Notification.permission;
      if (permission !== "granted") {
        setError("Notifications are blocked in your browser settings.");
        return;
      }
      const { data } = await notificationsApi.vapidKey();
      const registration = await navigator.serviceWorker.register("/service-worker.js");
      const existing = await registration.pushManager.getSubscription();
      const subscription = existing || await registration.pushManager.subscribe({
        userVisibleOnly: true,
        applicationServerKey: urlBase64ToUint8Array(data.publicKey),
      });
      await notificationsApi.savePushSubscription({
        endpoint: subscription.endpoint,
        p256dh: arrayBufferToBase64Url(subscription.getKey("p256dh")),
        auth: arrayBufferToBase64Url(subscription.getKey("auth")),
      });
      setPushEnabled(true);
      setError("");
    } catch (subscriptionError) {
      setError(subscriptionError.response?.data?.message || "Could not enable browser push notifications.");
    }
  };

  const markRead = async (item) => {
    try {
      await notificationsApi.markRead(item.id);
      setNotifications((current) => current.map((notification) => notification.id === item.id
        ? { ...notification, read: true }
        : notification));
    } catch {
      setError("Could not mark this notification as read.");
    }
  };

  return (
    <div className="notification-bell-wrap">
      {toast && (
        <div className="realtime-toast" role="status">
          <div><strong>{toast.title}</strong><span>{toast.message}</span></div>
          <button type="button" className="icon-button" onClick={() => setToast(null)} aria-label="Dismiss notification">
            <X size={15} />
          </button>
        </div>
      )}
      <button
        type="button"
        className="notification-bell"
        aria-label={`Notifications${unread ? `, ${unread} unread` : ""}`}
        aria-expanded={open}
        onClick={() => setOpen((value) => !value)}
      >
        <Bell size={17} />
        {unread > 0 && <span>{unread > 99 ? "99+" : unread}</span>}
      </button>
      {open && (
        <div className="notification-dropdown">
          <div className="notification-dropdown-heading">
            <strong>Notifications</strong>
            <button type="button" className="text-button" onClick={() => void reload()}>Refresh</button>
          </div>
          {typeof Notification !== "undefined" && Notification.permission !== "denied" && !pushEnabled && (
            <button type="button" className="notification-permission" onClick={enableBrowserNotifications}>
              {Notification.permission === "granted" ? "Set up background alerts" : "Enable browser alerts"}
            </button>
          )}
          <button type="button" className="notification-permission" onClick={() => {
            const enabled = !soundEnabled;
            setSoundEnabled(enabled);
            localStorage.setItem("farmconnect-notification-sound", enabled ? "on" : "off");
            if (enabled) playChime();
          }}>
            {soundEnabled ? "Turn notification chime off" : "Turn notification chime on"}
          </button>
          {error && <p className="notification-error">{error}</p>}
          {notifications.length === 0 ? <p className="notification-empty">You’re all caught up.</p> : (
            <div className="notification-dropdown-list">
              {notifications.slice(0, 8).map((item) => (
                <article className={item.read ? "" : "notification-unread"} key={item.id}>
                  <div><strong>{item.title}</strong><span>{item.message}</span><small>{new Date(item.createdAt).toLocaleString()}</small></div>
                  {!item.read && (
                    <button type="button" className="text-button" onClick={() => void markRead(item)} aria-label="Mark notification read">
                      <Check size={14} />
                    </button>
                  )}
                </article>
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  );
}

function urlBase64ToUint8Array(value) {
  const padded = value + "=".repeat((4 - value.length % 4) % 4);
  const base64 = padded.replace(/-/g, "+").replace(/_/g, "/");
  return Uint8Array.from(window.atob(base64), (character) => character.charCodeAt(0));
}

function arrayBufferToBase64Url(buffer) {
  const bytes = new Uint8Array(buffer);
  let binary = "";
  bytes.forEach((byte) => { binary += String.fromCharCode(byte); });
  return window.btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function playChime() {
  const AudioContextClass = window.AudioContext || window.webkitAudioContext;
  if (!AudioContextClass) return;
  const context = new AudioContextClass();
  const oscillator = context.createOscillator();
  const gain = context.createGain();
  oscillator.frequency.value = 760;
  gain.gain.setValueAtTime(0.035, context.currentTime);
  gain.gain.exponentialRampToValueAtTime(0.001, context.currentTime + 0.16);
  oscillator.connect(gain);
  gain.connect(context.destination);
  oscillator.start();
  oscillator.stop(context.currentTime + 0.16);
  oscillator.addEventListener("ended", () => { void context.close(); }, { once: true });
}
