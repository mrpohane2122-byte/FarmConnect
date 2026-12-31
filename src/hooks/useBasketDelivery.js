import { useEffect, useMemo, useState } from "react";
import { farmsApi } from "../api/client.js";
import { toCoordinates } from "../utils/location.js";

/**
 * Asks the API which basket items can reach the delivery point. It only informs the shopper:
 * the basket is never changed here, and the order endpoint repeats the check.
 */
export function useBasketDelivery(items, pin) {
  const farmIds = [...new Set(items.map((item) => item.farmId).filter(Boolean))].sort().join(",");
  const point = toCoordinates(pin.latitude, pin.longitude);
  const latitude = point?.latitude;
  const longitude = point?.longitude;
  const [result, setResult] = useState({ checking: false, statuses: {} });

  useEffect(() => {
    if (!farmIds || latitude === undefined) {
      setResult({ checking: false, statuses: {} });
      return undefined;
    }
    const controller = new AbortController();
    setResult((current) => ({ ...current, checking: true }));
    const timer = window.setTimeout(async () => {
      try {
        const { data } = await farmsApi.deliveryCheck(farmIds, latitude, longitude, controller.signal);
        if (controller.signal.aborted) return;
        setResult({
          checking: false,
          statuses: Object.fromEntries(data.map((farm) => [farm.farmId, farm.deliveryStatus])),
        });
      } catch {
        // Let checkout go ahead when the check itself fails; the server still validates the order.
        if (!controller.signal.aborted) setResult({ checking: false, statuses: {} });
      }
    }, 250);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [farmIds, latitude, longitude]);

  return useMemo(() => ({
    checking: result.checking,
    undeliverableItems: items.filter((item) => {
      const status = result.statuses[item.farmId];
      return status !== undefined && status !== "DELIVERABLE";
    }),
  }), [items, result]);
}
