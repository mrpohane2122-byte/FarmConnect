import { useEffect, useRef, useState } from "react";
import { Crosshair, LoaderCircle, MapPin, Search, X } from "lucide-react";
import { formatLocationLabel, reverseGeocode, searchGoogleLocations, searchLocations } from "../utils/location.js";

function formatSuggestion(result) {
  const label = formatLocationLabel(result.address);
  return {
    label,
    fullAddress: result.display_name,
    lat: Number(result.lat),
    lng: Number(result.lon),
  };
}

export default function LocationDrawer({ open, onClose, onSelect }) {
  const [query, setQuery] = useState("");
  const [suggestions, setSuggestions] = useState([]);
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState("");
  const [gpsLoading, setGpsLoading] = useState(false);
  const [gpsError, setGpsError] = useState("");
  const inputRef = useRef(null);

  useEffect(() => {
    if (!open) return undefined;
    const handleKeyDown = (event) => {
      if (event.key === "Escape") onClose();
    };
    window.addEventListener("keydown", handleKeyDown);
    window.setTimeout(() => inputRef.current?.focus(), 80);
    return () => window.removeEventListener("keydown", handleKeyDown);
  }, [open, onClose]);

  useEffect(() => {
    if (!open) return undefined;
    const trimmedQuery = query.trim();
    if (!trimmedQuery) {
      setSuggestions([]);
      setSearching(false);
      setSearchError("");
      return undefined;
    }

    const controller = new AbortController();
    const timer = window.setTimeout(async () => {
      setSearching(true);
      setSearchError("");
      try {
        const results = await searchLocations(trimmedQuery, controller.signal);
        let nextSuggestions = results.map(formatSuggestion);
        if (nextSuggestions.length === 0) {
          nextSuggestions = await searchGoogleLocations(trimmedQuery, controller.signal);
        }
        setSuggestions(nextSuggestions);
      } catch (error) {
        if (error.name !== "AbortError") {
          setSuggestions([]);
          setSearchError(error.message || "Could not search locations.");
        }
      } finally {
        if (!controller.signal.aborted) setSearching(false);
      }
    }, 350);

    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [open, query]);

  const chooseLocation = (location) => {
    onSelect(location);
    onClose();
  };

  const useCurrentLocation = () => {
    setGpsError("");
    if (!navigator.geolocation) {
      setGpsError("Location access is not supported by this browser.");
      return;
    }

    setGpsLoading(true);
    navigator.geolocation.getCurrentPosition(
      async ({ coords }) => {
        let place = { label: "Current location", fullAddress: "Your current location" };
        try {
          const result = await reverseGeocode(coords.latitude, coords.longitude);
          place = { label: formatLocationLabel(result.address), fullAddress: result.display_name };
        } catch {
          // GPS already gave us the coordinates; only the place name is missing.
        }
        setGpsLoading(false);
        chooseLocation({ ...place, lat: coords.latitude, lng: coords.longitude });
      },
      (error) => {
        setGpsLoading(false);
        setGpsError(error.code === error.PERMISSION_DENIED
          ? "Location permission was denied. Enable it in your browser settings and try again."
          : "Could not get your current location. Try searching for your area instead.");
      },
      { enableHighAccuracy: true, timeout: 10000, maximumAge: 300000 },
    );
  };

  if (!open) return null;

  return (
    <div
      className="drawer-backdrop location-drawer-backdrop"
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <aside className="location-drawer" role="dialog" aria-modal="true" aria-labelledby="location-drawer-title">
        <div className="location-drawer-header">
          <div>
            <p className="eyebrow">DELIVERY LOCATION</p>
            <h2 id="location-drawer-title">Where should we deliver?</h2>
            <p className="location-drawer-intro">Set your location to see the freshest harvests near you.</p>
          </div>
          <button type="button" className="icon-button drawer-close-button" onClick={onClose} aria-label="Close location selector">
            <X size={18} />
          </button>
        </div>

        <div className="location-drawer-body">
          <label className="location-search-field" htmlFor="location-search">
            <Search size={17} aria-hidden="true" />
            <input
              ref={inputRef}
              id="location-search"
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Search for area, street name.."
              autoComplete="off"
            />
            {searching && <LoaderCircle className="location-spinner" size={16} aria-label="Searching" />}
          </label>

          <button type="button" className="current-location-card" onClick={useCurrentLocation} disabled={gpsLoading}>
            <span className="current-location-icon"><Crosshair size={18} /></span>
            <span><strong>{gpsLoading ? "Fetching location..." : "Get current location"}</strong><small>Using GPS</small></span>
          </button>
          {gpsError && <p className="location-inline-error">{gpsError}</p>}

          {searchError && <p className="location-inline-error">{searchError}</p>}
          {query.trim() && !searching && !searchError && suggestions.length === 0 && (
            <p className="location-empty">No locations found</p>
          )}
          {suggestions.length > 0 && (
            <div className="location-suggestions" role="listbox" aria-label="Location suggestions">
              {suggestions.map((location) => (
                <button
                  type="button"
                  className="location-suggestion"
                  key={`${location.lat}-${location.lng}-${location.fullAddress}`}
                  onClick={() => chooseLocation(location)}
                >
                  <MapPin size={17} aria-hidden="true" />
                  <span><strong>{location.label}</strong><small>{location.fullAddress}</small></span>
                </button>
              ))}
            </div>
          )}
        </div>
      </aside>
    </div>
  );
}
