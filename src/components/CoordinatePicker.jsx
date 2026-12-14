import { useMemo, useState } from "react";
import GoogleMapsView from "./GoogleMapsView.jsx";

export default function CoordinatePicker({ label, latitude, longitude, onChange }) {
  const [locationError, setLocationError] = useState("");
  const hasLocation = latitude !== null && latitude !== "" && latitude !== undefined
    && longitude !== null && longitude !== "" && longitude !== undefined
    && Number.isFinite(Number(latitude)) && Number.isFinite(Number(longitude));
  const markerPosition = hasLocation ? [Number(latitude), Number(longitude)] : null;
  const markers = useMemo(() => markerPosition ? [{
    id: "selected-location",
    position: markerPosition,
    title: label,
    label: "P",
    color: "#b85b4e",
  }] : [], [label, latitude, longitude]);

  const useMyLocation = () => {
    setLocationError("");
    if (!navigator.geolocation) {
      setLocationError("Location access is not available in this browser.");
      return;
    }
    navigator.geolocation.getCurrentPosition(
      ({ coords }) => {
        onChange(coords.latitude, coords.longitude);
        setLocationError("");
      },
      () => setLocationError("Could not get your location. Choose a point on the map or enter coordinates below."),
      { enableHighAccuracy: true, timeout: 10000 },
    );
  };

  return (
    <div className="coordinate-picker">
      <div className="coordinate-picker-heading">
        <strong>{label}</strong>
        <button type="button" className="text-button" onClick={useMyLocation}>Use my location</button>
      </div>
      <GoogleMapsView
        className="coordinate-map"
        center={markerPosition || [18.5204, 73.8567]}
        markers={markers}
        onMapClick={(lat, lng) => {
          onChange(lat, lng);
          setLocationError("");
        }}
      />
      <div className="coordinate-picker-coordinates">
        <label>Latitude<input type="number" min="-90" max="90" step="any" value={latitude ?? ""} onChange={(event) => onChange(event.target.value, longitude ?? "")} /></label>
        <label>Longitude<input type="number" min="-180" max="180" step="any" value={longitude ?? ""} onChange={(event) => onChange(latitude ?? "", event.target.value)} /></label>
      </div>
      <span className="coordinate-picker-hint">
        {hasLocation ? `${Number(latitude).toFixed(5)}, ${Number(longitude).toFixed(5)}` : "Click the map, use your location, or enter coordinates."}
      </span>
      {locationError && <span className="coordinate-picker-error">{locationError}</span>}
    </div>
  );
}
