import { useEffect, useRef, useState } from "react";
import { importLibrary, setOptions } from "@googlemaps/js-api-loader";

const apiKey = import.meta.env.VITE_GOOGLE_MAPS_API_KEY?.trim();
let mapsPromise;

function loadGoogleMaps() {
  if (!apiKey) {
    return Promise.reject(new Error("VITE_GOOGLE_MAPS_API_KEY is not configured."));
  }
  if (!mapsPromise) {
    setOptions({ key: apiKey, v: "weekly" });
    mapsPromise = importLibrary("maps").then((library) => library.Map);
  }
  return mapsPromise;
}

function validPosition(position) {
  return Array.isArray(position)
    && position.length === 2
    && Number.isFinite(Number(position[0]))
    && Number.isFinite(Number(position[1]));
}

export default function GoogleMapsView({
  className = "",
  center = [18.5204, 73.8567],
  zoom = 12,
  markers = [],
  paths = [],
  onMapClick,
  fitBoundsOnUpdate = false,
  followCenter = false,
}) {
  const containerRef = useRef(null);
  const mapRef = useRef(null);
  const markerRefs = useRef(new Map());
  const pathRefs = useRef(new Map());
  const onMapClickRef = useRef(onMapClick);
  const fitBoundsRef = useRef(false);
  const [map, setMap] = useState(null);
  const [mapError, setMapError] = useState("");

  onMapClickRef.current = onMapClick;

  useEffect(() => {
    let active = true;
    if (!apiKey) {
      setMapError("Add VITE_GOOGLE_MAPS_API_KEY to your local .env and restart the frontend to use Google Maps.");
      return () => { active = false; };
    }
    loadGoogleMaps()
      .then((Map) => {
        if (!active || !containerRef.current) return;
        const instance = new Map(containerRef.current, {
          center: { lat: Number(center[0]), lng: Number(center[1]) },
          zoom,
          clickableIcons: false,
          fullscreenControl: false,
          mapTypeControl: false,
          streetViewControl: false,
          gestureHandling: "greedy",
        });
        instance.addListener("click", (event) => {
          if (event.latLng) {
            onMapClickRef.current?.(event.latLng.lat(), event.latLng.lng());
          }
        });
        mapRef.current = instance;
        setMap(instance);
      })
      .catch((error) => {
        console.error("Could not load Google Maps:", error);
        if (active) {
          setMapError("Google Maps could not load. Check the API key, Maps JavaScript API, billing, and website restrictions.");
        }
      });

    return () => {
      active = false;
      markerRefs.current.forEach((marker) => marker.setMap(null));
      markerRefs.current.clear();
      pathRefs.current.forEach((line) => line.setMap(null));
      pathRefs.current.clear();
      mapRef.current = null;
    };
  }, []);

  useEffect(() => {
    if (map && followCenter && validPosition(center)) {
      map.panTo({ lat: Number(center[0]), lng: Number(center[1]) });
    }
  }, [center, followCenter, map]);

  useEffect(() => {
    if (!map) return;
    const googleMaps = window.google.maps;
    const activeKeys = new Set();
    markers.filter((marker) => validPosition(marker.position)).forEach((marker) => {
      const key = marker.id || `${marker.position[0]},${marker.position[1]}`;
      activeKeys.add(key);
      const position = {
        lat: Number(marker.position[0]),
        lng: Number(marker.position[1]),
      };
      const options = {
        map,
        position,
        title: marker.title || "",
        label: marker.label ? {
          text: marker.label,
          color: "#fff",
          fontWeight: "700",
          fontSize: "11px",
        } : undefined,
        icon: {
          path: googleMaps.SymbolPath.CIRCLE,
          fillColor: marker.color || "#547357",
          fillOpacity: 1,
          strokeColor: "#fff",
          strokeWeight: 2,
          scale: marker.scale || 11,
        },
      };
      const existing = markerRefs.current.get(key);
      if (existing) existing.setOptions(options);
      else markerRefs.current.set(key, new googleMaps.Marker(options));
    });
    markerRefs.current.forEach((marker, key) => {
      if (!activeKeys.has(key)) {
        marker.setMap(null);
        markerRefs.current.delete(key);
      }
    });

    const activePathKeys = new Set();
    paths.filter((path) => path.positions?.length > 1
      && path.positions.every(validPosition)).forEach((path, index) => {
      const key = path.id || String(index);
      activePathKeys.add(key);
      const options = {
        map,
        path: path.positions.map(([lat, lng]) => ({ lat: Number(lat), lng: Number(lng) })),
        strokeColor: path.color || "#486d4a",
        strokeOpacity: path.opacity ?? 0.75,
        strokeWeight: path.weight || 4,
        geodesic: true,
      };
      const existing = pathRefs.current.get(key);
      if (existing) existing.setOptions(options);
      else pathRefs.current.set(key, new googleMaps.Polyline(options));
    });
    pathRefs.current.forEach((line, key) => {
      if (!activePathKeys.has(key)) {
        line.setMap(null);
        pathRefs.current.delete(key);
      }
    });

    if (fitBoundsOnUpdate && !fitBoundsRef.current) {
      const positions = [
        ...markers.filter((marker) => validPosition(marker.position)).map((marker) => marker.position),
        ...paths.flatMap((path) => path.positions || []).filter(validPosition),
      ];
      if (positions.length > 1) {
        const bounds = new googleMaps.LatLngBounds();
        positions.forEach(([lat, lng]) => bounds.extend({ lat: Number(lat), lng: Number(lng) }));
        map.fitBounds(bounds, 36);
        fitBoundsRef.current = true;
      } else if (positions.length === 1) {
        map.setCenter({ lat: Number(positions[0][0]), lng: Number(positions[0][1]) });
        map.setZoom(13);
        fitBoundsRef.current = true;
      }
    }
  }, [fitBoundsOnUpdate, map, markers, paths]);

  return (
    <div className={`google-map-shell ${className}${mapError ? " map-error" : ""}`}>
      <div className="google-map-canvas" ref={containerRef} />
      {mapError && <p className="google-map-message" role="status">{mapError}</p>}
    </div>
  );
}
