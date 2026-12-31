import { useCallback, useState } from "react";
import { getSavedLocation, saveLocation } from "../utils/location.js";

/** The delivery location shared by every storefront page, persisted between visits. */
export function useDeliveryLocation() {
  const [location, setLocation] = useState(getSavedLocation);
  const selectLocation = useCallback((next) => {
    const saved = saveLocation(next);
    if (saved) setLocation(saved);
  }, []);
  return [location, selectLocation];
}
