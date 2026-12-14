import { useCallback, useEffect, useRef, useState } from "react";
import { Client } from "@stomp/stompjs";
import SockJS from "sockjs-client";

function websocketUrl() {
  const apiUrl = import.meta.env.VITE_API_URL || `${window.location.origin}/api`;
  const api = new URL(apiUrl, window.location.origin);
  return `${api.protocol}//${api.host}/ws`;
}

export default function useOrderWebSocket({
  orderId,
  enabled = true,
  onNotification,
  onOffer,
  onAvailability,
  onEvent,
  onLocation,
} = {}) {
  const [connected, setConnected] = useState(false);
  const clientRef = useRef(null);
  const handlersRef = useRef({});
  handlersRef.current = { onNotification, onOffer, onAvailability, onEvent, onLocation };

  useEffect(() => {
    const token = localStorage.getItem("farmconnect-token");
    const role = localStorage.getItem("farmconnect-role");
    if (!enabled || !token) return undefined;

    const client = new Client({
      webSocketFactory: () => new SockJS(websocketUrl()),
      connectHeaders: { Authorization: `Bearer ${token}` },
      reconnectDelay: 5000,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      onConnect: () => {
        setConnected(true);
        client.subscribe("/user/queue/notifications", (frame) => {
          handlersRef.current.onNotification?.(JSON.parse(frame.body));
        });
        if (role === "DELIVERY_PARTNER") {
          client.subscribe("/user/queue/delivery-offers", (frame) => {
            handlersRef.current.onOffer?.(JSON.parse(frame.body));
          });
          client.subscribe("/user/queue/availability", (frame) => {
            handlersRef.current.onAvailability?.(JSON.parse(frame.body));
          });
        }
        if (role === "ADMIN") {
          client.subscribe("/topic/admin/control-tower", (frame) => {
            handlersRef.current.onEvent?.(JSON.parse(frame.body));
          });
        }
        if (orderId) {
          client.subscribe(`/topic/order.${orderId}`, (frame) => {
            handlersRef.current.onEvent?.(JSON.parse(frame.body));
          });
          client.subscribe(`/topic/order.${orderId}.location`, (frame) => {
            handlersRef.current.onLocation?.(JSON.parse(frame.body));
          });
        }
      },
      onDisconnect: () => setConnected(false),
      onWebSocketClose: () => setConnected(false),
      onStompError: (frame) => {
        setConnected(false);
        console.error("FarmConnect realtime connection failed:", frame.headers.message);
      },
    });

    clientRef.current = client;
    client.activate();
    return () => {
      clientRef.current = null;
      setConnected(false);
      void client.deactivate();
    };
  }, [enabled, orderId]);

  const publishLocation = useCallback((location) => {
    const client = clientRef.current;
    if (!client?.connected) return false;
    client.publish({
      destination: "/app/delivery.location",
      body: JSON.stringify(location),
    });
    return true;
  }, []);

  return { connected, publishLocation };
}
