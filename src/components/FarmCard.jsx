import { useState } from "react";
import { ArrowRight, MapPin, Sprout, Truck } from "lucide-react";
import { Link, useLocation } from "react-router-dom";
import { deliveryLabel, describeCategory, formatDistance } from "../utils/farms.js";

const VISIBLE_CATEGORIES = 3;

export function FarmImage({ farm, className }) {
  const [failedUrl, setFailedUrl] = useState("");
  const showImage = farm.imageUrl && farm.imageUrl !== failedUrl;
  return (
    <div className={className}>
      {showImage ? (
        <img src={farm.imageUrl} alt="" loading="lazy" onError={() => setFailedUrl(farm.imageUrl)} />
      ) : (
        <span className="farm-image-placeholder" aria-hidden="true"><Sprout size={42} strokeWidth={1.3} /></span>
      )}
    </div>
  );
}

export function DeliveryBadge({ status, hasLocation }) {
  return (
    <span className={`delivery-badge delivery-${(status || "UNKNOWN").toLowerCase()}`}>
      <Truck size={13} aria-hidden="true" /> {deliveryLabel(status, hasLocation)}
    </span>
  );
}

export default function FarmCard({ farm, hasLocation }) {
  const { pathname, search } = useLocation();
  const extraCategories = farm.categories.length - VISIBLE_CATEGORIES;
  return (
    <article className="farm-card">
      <FarmImage farm={farm} className="farm-card-image" />
      <div className="farm-card-body">
        {farm.matchedProducts?.length > 0 && (
          <p className="farm-card-match">{farm.matchedProducts.join(", ")} available</p>
        )}
        <h3>
          <Link to={`/farms/${farm.id}`} state={{ from: `${pathname}${search}#shop` }}>{farm.name}</Link>
        </h3>
        <p className="farm-card-location">
          <MapPin size={14} aria-hidden="true" />
          <span>{farm.location || "Location not listed"}{farm.distanceKm != null && ` · ${formatDistance(farm.distanceKm)}`}</span>
        </p>
        {farm.description && <p className="farm-card-description">{farm.description}</p>}
        {farm.categories.length > 0 && (
          <ul className="farm-card-categories" aria-label="Available produce">
            {farm.categories.slice(0, VISIBLE_CATEGORIES).map((category) => (
              <li key={category}>{describeCategory(category).name}</li>
            ))}
            {extraCategories > 0 && <li>+{extraCategories} more</li>}
          </ul>
        )}
        <div className="farm-card-footer">
          <DeliveryBadge status={farm.deliveryStatus} hasLocation={hasLocation} />
          <span className="farm-card-count">
            {farm.productCount === 0 ? "Nothing in stock today" : `${farm.productCount} ${farm.productCount === 1 ? "product" : "products"}`}
            <ArrowRight size={14} aria-hidden="true" />
          </span>
        </div>
      </div>
    </article>
  );
}

export function FarmCardSkeletons({ count = 6 }) {
  return Array.from({ length: count }, (_, index) => (
    <div className="farm-card farm-card-skeleton" key={index} aria-hidden="true">
      <div className="farm-card-image" />
      <div className="farm-card-body"><span /><span /><span /></div>
    </div>
  ));
}
