import { importLibrary, setOptions } from "@googlemaps/js-api-loader";

const LOCATION_STORAGE_KEY = "farmfresh-location";
const googleMapsApiKey = import.meta.env.VITE_GOOGLE_MAPS_API_KEY?.trim();
let placesLibraryPromise;

export function getSavedLocation() {
  try {
    const saved = JSON.parse(localStorage.getItem(LOCATION_STORAGE_KEY) || "null");
    if (!saved || !saved.label || !Number.isFinite(Number(saved.lat)) || !Number.isFinite(Number(saved.lng))) {
      return null;
    }
    return {
      label: saved.label,
      fullAddress: saved.fullAddress || saved.label,
      lat: Number(saved.lat),
      lng: Number(saved.lng),
    };
  } catch {
    return null;
  }
}

export function saveLocation(location) {
  const normalized = {
    label: location.label,
    fullAddress: location.fullAddress || location.label,
    lat: Number(location.lat),
    lng: Number(location.lng),
  };
  localStorage.setItem(LOCATION_STORAGE_KEY, JSON.stringify(normalized));
  return normalized;
}

export function formatLocationLabel(address = {}) {
  const locality = address.neighbourhood
    || address.suburb
    || address.village
    || address.town
    || address.city_district
    || address.city
    || address.municipality;
  const city = address.city || address.town || address.municipality || address.county;

  if (locality && city && locality.toLowerCase() !== city.toLowerCase()) {
    return `${locality}, ${city}`;
  }
  return locality || city || address.state_district || address.state || "Selected location";
}

export async function searchLocations(query, signal) {
  const url = `https://nominatim.openstreetmap.org/search?format=json&q=${encodeURIComponent(query)}&countrycodes=in&limit=5`;
  const response = await fetch(url, {
    signal,
    headers: { "Accept-Language": "en" },
  });
  if (!response.ok) throw new Error("Location search is temporarily unavailable.");
  return response.json();
}

async function loadPlacesLibrary() {
  if (!googleMapsApiKey) return null;
  if (!placesLibraryPromise) {
    setOptions({ key: googleMapsApiKey, v: "weekly" });
    placesLibraryPromise = importLibrary("places");
  }
  return placesLibraryPromise;
}

// Nominatim is excellent for addresses and localities, but its OSM dataset may
// not contain every commercial building. Google Places fills that gap when a
// browser-restricted Maps key has Places API access enabled.
export async function searchGoogleLocations(query, signal) {
  const places = await loadPlacesLibrary();
  if (!places || signal?.aborted) return [];

  const { AutocompleteSuggestion } = places;
  if (!AutocompleteSuggestion?.fetchAutocompleteSuggestions) return [];

  const response = await AutocompleteSuggestion.fetchAutocompleteSuggestions({
    input: query,
    includedRegionCodes: ["in"],
  });
  if (signal?.aborted) return [];

  return Promise.all((response.suggestions || []).slice(0, 5).map(async (suggestion) => {
    const prediction = suggestion.placePrediction;
    if (!prediction) return null;
    const place = prediction.toPlace();
    await place.fetchFields({ fields: ["displayName", "formattedAddress", "location"] });
    if (!place.location) return null;
    return {
      label: place.displayName || prediction.text?.toString() || query,
      fullAddress: place.formattedAddress || prediction.text?.toString() || query,
      lat: place.location.lat(),
      lng: place.location.lng(),
    };
  })).then((results) => results.filter(Boolean));
}

export async function reverseGeocode(lat, lng, signal) {
  const url = `https://nominatim.openstreetmap.org/reverse?format=json&lat=${encodeURIComponent(lat)}&lon=${encodeURIComponent(lng)}`;
  const response = await fetch(url, {
    signal,
    headers: { "Accept-Language": "en" },
  });
  if (!response.ok) throw new Error("Could not identify this location.");
  return response.json();
}
