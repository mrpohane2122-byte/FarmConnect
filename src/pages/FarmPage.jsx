import { useCallback, useEffect, useRef, useState } from "react";
import { useDispatch } from "react-redux";
import { Link, useLocation, useNavigate, useParams } from "react-router-dom";
import { ArrowLeft, MapPin, Search, Sprout } from "lucide-react";
import { farmsApi } from "../api/client.js";
import { DeliveryBadge, FarmImage } from "../components/FarmCard.jsx";
import ProductCard from "../components/ProductCard.jsx";
import StorefrontLayout from "../components/StorefrontLayout.jsx";
import { useDeliveryLocation } from "../hooks/useDeliveryLocation.js";
import { usePagedRequest } from "../hooks/usePagedRequest.js";
import { addToCart } from "../store/cartSlice.js";
import { describeCategory, formatDistance, toStorefrontProduct } from "../utils/farms.js";

const PAGE_SIZE = 24;

export default function FarmPage() {
  const { farmId } = useParams();
  // Remount per farm so one farm's catalog or filters can never show under another.
  return <FarmStorefront key={farmId} farmId={farmId} />;
}

function FarmStorefront({ farmId }) {
  const dispatch = useDispatch();
  const navigate = useNavigate();
  const { state: navigationState } = useLocation();
  const [location, selectLocation] = useDeliveryLocation();
  const [locationOpen, setLocationOpen] = useState(false);
  const [marketSearch, setMarketSearch] = useState("");
  const [catalogSearch, setCatalogSearch] = useState("");
  const [query, setQuery] = useState("");
  const [category, setCategory] = useState("");
  const [lastAdded, setLastAdded] = useState("");
  const addedTimerRef = useRef(0);
  const [details, setDetails] = useState({ status: "loading", farm: null });
  const latitude = location?.lat;
  const longitude = location?.lng;

  const loadDetails = useCallback(async (signal) => {
    // Hide the previous answer while re-checking so a stale "delivers to you" is never shown.
    setDetails(({ farm }) => ({ status: "loading", farm: farm && { ...farm, deliveryStatus: null, distanceKm: null } }));
    try {
      const { data } = await farmsApi.details(farmId, { latitude, longitude }, signal);
      if (!signal?.aborted) setDetails({ status: "ready", farm: data });
    } catch (error) {
      if (signal?.aborted) return;
      const missing = [400, 404].includes(error.response?.status);
      setDetails({ status: missing ? "missing" : "error", farm: null });
    }
  }, [farmId, latitude, longitude]);

  useEffect(() => {
    const controller = new AbortController();
    void loadDetails(controller.signal);
    return () => controller.abort();
  }, [loadDetails]);

  const requestProducts = useCallback((page, signal) => farmsApi.products(farmId, {
    q: query || undefined, category: category || undefined, page, size: PAGE_SIZE,
  }, signal), [farmId, query, category]);
  const catalog = usePagedRequest(requestProducts);

  useEffect(() => {
    const timer = window.setTimeout(() => setQuery(catalogSearch.trim()), 350);
    return () => window.clearTimeout(timer);
  }, [catalogSearch]);

  useEffect(() => {
    window.scrollTo(0, 0);
    return () => window.clearTimeout(addedTimerRef.current);
  }, []);

  const { farm, status } = details;
  const deliveryStatus = farm?.deliveryStatus;
  let unavailableReason = "";
  if (location && deliveryStatus !== "DELIVERABLE") {
    unavailableReason = status === "loading" ? "Checking delivery" : "This farm can’t deliver to your location";
  }

  const handleAdd = (product) => {
    dispatch(addToCart(product));
    setLastAdded(product.id);
    window.clearTimeout(addedTimerRef.current);
    addedTimerRef.current = window.setTimeout(() => setLastAdded(""), 900);
  };
  const reload = () => {
    void loadDetails();
    void catalog.reload();
  };

  let content;
  if (status === "missing") {
    content = (
      <div className="no-results farm-page-message">
        <Sprout size={28} aria-hidden="true" />
        <h1>This farm isn’t available</h1>
        <p>The link may be wrong, or the farm may have stopped selling on FarmFresh.</p>
        <Link className="button button-dark" to="/#shop">Browse other farms</Link>
      </div>
    );
  } else if (status === "error") {
    content = (
      <div className="no-results farm-page-message" role="alert">
        <h1>We couldn’t load this farm</h1>
        <p>Check your connection and try again.</p>
        <button type="button" className="button button-dark" onClick={reload}>Try again</button>
      </div>
    );
  } else if (!farm) {
    content = <p className="no-results farm-page-message" role="status">Loading farm…</p>;
  } else {
    content = (
      <>
        <header className="farm-header">
          <FarmImage farm={farm} className="farm-header-image" />
          <div className="farm-header-copy">
            <h1>{farm.name}</h1>
            <p className="farm-card-location">
              <MapPin size={15} aria-hidden="true" />
              <span>{farm.location || "Location not listed"}{farm.distanceKm != null && ` · ${formatDistance(farm.distanceKm)}`}</span>
            </p>
            {farm.description && <p className="farm-header-description">{farm.description}</p>}
            {farm.categories.length > 0 && (
              <ul className="farm-card-categories" aria-label="Available produce">
                {farm.categories.map((name) => <li key={name}>{describeCategory(name).name}</li>)}
              </ul>
            )}
            {status === "loading"
              ? <span className="delivery-badge delivery-unknown" role="status">Checking delivery…</span>
              : <DeliveryBadge status={deliveryStatus} hasLocation={Boolean(location)} />}
          </div>
        </header>

        {status === "ready" && deliveryStatus !== "DELIVERABLE" && (
          <div className="location-prompt" role="status">
            <MapPin size={20} aria-hidden="true" />
            <p>
              {!location && <><strong>Where should we deliver?</strong> Choose a location to check that this farm can reach you.</>}
              {location && deliveryStatus === "OUT_OF_RANGE" && <><strong>{farm.name} doesn’t deliver to {location.label}.</strong> You can look around, but ordering is off for this location.</>}
              {location && deliveryStatus === "UNKNOWN" && <><strong>We can’t confirm delivery from this farm.</strong> It hasn’t set its pickup point yet, so ordering is off.</>}
            </p>
            <button type="button" className="button button-dark" onClick={() => setLocationOpen(true)}>{location ? "Change location" : "Choose location"}</button>
          </div>
        )}

        <section aria-labelledby="catalog-title">
          <div className="farm-results-heading">
            <div>
              <h2 id="catalog-title">Produce from <em>this farm</em></h2>
              <p role="status">{catalog.status === "ready" ? `${catalog.totalItems} ${catalog.totalItems === 1 ? "item" : "items"}` : ""}</p>
            </div>
            <label className="market-search-field catalog-search">
              <Search size={17} aria-hidden="true" />
              <span className="sr-only">Search this farm’s produce</span>
              <input type="search" value={catalogSearch} onChange={(event) => setCatalogSearch(event.target.value)} placeholder="Search this farm" maxLength={80} autoComplete="off" />
            </label>
          </div>
          {farm.categories.length > 1 && (
            <div className="category-row farm-category-row" role="group" aria-label="Filter produce by category">
              {["", ...farm.categories].map((name) => (
                <button type="button" key={name} className={`category-chip${category === name ? " active" : ""}`} aria-pressed={category === name} onClick={() => setCategory(name)}>
                  <span aria-hidden="true">{name ? describeCategory(name).icon : "🌱"}</span>{name ? describeCategory(name).name : "All produce"}
                </button>
              ))}
            </div>
          )}
          {catalog.status === "error" ? (
            <div className="no-results" role="alert">
              <h3>We couldn’t load this farm’s produce</h3>
              <button type="button" className="button button-dark" onClick={catalog.reload}>Try again</button>
            </div>
          ) : catalog.items.length === 0 ? (
            catalog.status === "loading" ? <p className="no-results" role="status">Loading produce…</p> : (
              <div className="no-results">
                <h3>{query || category ? "Nothing here matches that" : "No produce listed right now"}</h3>
                {query || category ? (
                  <button type="button" className="button button-dark" onClick={() => { setCatalogSearch(""); setQuery(""); setCategory(""); }}>Show all produce</button>
                ) : <p>Check back once this farm lists its next harvest.</p>}
              </div>
            )
          ) : (
            <>
              <div className={`product-grid${catalog.status === "loading" ? " is-refreshing" : ""}`} aria-busy={catalog.status === "loading"}>
                {catalog.items.map((item) => {
                  const product = toStorefrontProduct(item);
                  return <ProductCard key={product.id} product={product} onAdd={handleAdd} added={lastAdded === product.id} unavailableReason={unavailableReason} />;
                })}
              </div>
              {catalog.error && <p className="load-more-error" role="alert">We couldn’t load more produce. Please try again.</p>}
              {catalog.hasMore && catalog.status !== "loading" && (
                <button type="button" className="button load-more" onClick={catalog.loadMore} disabled={catalog.status === "loading-more"}>
                  {catalog.status === "loading-more" ? "Loading…" : "Show more produce"}
                </button>
              )}
            </>
          )}
        </section>
      </>
    );
  }

  return (
    <StorefrontLayout
      location={location}
      onLocationSelect={selectLocation}
      locationOpen={locationOpen}
      onLocationOpenChange={setLocationOpen}
      search={marketSearch}
      onSearchChange={setMarketSearch}
      onSearchSubmit={() => navigate(marketSearch.trim() ? `/?q=${encodeURIComponent(marketSearch.trim())}#shop` : "/#shop")}
      onOrderPlaced={reload}
    >
      <div className="market-section farm-page">
        <Link className="farm-back" to={navigationState?.from || "/#shop"}><ArrowLeft size={16} aria-hidden="true" /> All farms</Link>
        {content}
      </div>
    </StorefrontLayout>
  );
}
