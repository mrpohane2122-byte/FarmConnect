import { categories } from "../data/products.js";

/** Display name and icon for a category stored by the API as lower-case text. */
export function describeCategory(name) {
  const known = categories.find((category) => category.id === name);
  return known
    ? { name: known.name, icon: known.icon }
    : { name: name.charAt(0).toUpperCase() + name.slice(1), icon: "🌱" };
}

export function deliveryLabel(status, hasLocation) {
  switch (status) {
    case "DELIVERABLE": return "Delivers to you";
    case "OUT_OF_RANGE": return "Outside delivery area";
    case "UNAVAILABLE": return "Not available";
    default: return hasLocation ? "Delivery not confirmed" : "Choose a location to check delivery";
  }
}

export function formatDistance(distanceKm) {
  return distanceKm < 1 ? "Less than 1 km away" : `${distanceKm.toFixed(1)} km away`;
}

/** Maps an API product to the shape the product card and basket already use. */
export function toStorefrontProduct(product) {
  let badge = "Fresh harvest";
  if (product.stockQuantity <= 0) badge = "Sold out";
  else if (product.stockQuantity < 6) badge = "Almost gone";
  return {
    ...product,
    category: (product.category || "produce").toLowerCase(),
    farm: product.farmName,
    image: product.imageUrl || null,
    imageAlt: product.name,
    color: "#e9dfc8",
    badge,
  };
}
