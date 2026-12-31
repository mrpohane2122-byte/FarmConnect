import { useCallback, useEffect, useRef, useState } from "react";
import { useLocation, useSearchParams } from "react-router-dom";
import { ArrowRight, ChevronDown, Clock3, Leaf, LoaderCircle, MapPin, Search, Sprout, Truck, X } from "lucide-react";
import { farmsApi } from "../api/client.js";
import FarmCard, { FarmCardSkeletons } from "../components/FarmCard.jsx";
import StorefrontLayout from "../components/StorefrontLayout.jsx";
import { useDeliveryLocation } from "../hooks/useDeliveryLocation.js";
import { usePagedRequest } from "../hooks/usePagedRequest.js";
import { describeCategory } from "../utils/farms.js";

const PAGE_SIZE = 12;
const SEARCH_DELAY_MS = 350;

export default function Home() {
  const { hash } = useLocation();
  const [params, setParams] = useSearchParams();
  const query = (params.get("q") || "").slice(0, 80);
  const category = params.get("category") || "";
  const [searchText, setSearchText] = useState(query);
  const appliedQueryRef = useRef(query);
  const [location, selectLocation] = useDeliveryLocation();
  const [locationOpen, setLocationOpen] = useState(false);
  const [categories, setCategories] = useState([]);
  const latitude = location?.lat;
  const longitude = location?.lng;

  const requestFarms = useCallback((page, signal) => farmsApi.discover({
    latitude, longitude, q: query || undefined, category: category || undefined, page, size: PAGE_SIZE,
  }, signal), [latitude, longitude, query, category]);
  const farms = usePagedRequest(requestFarms);

  const applyFilters = useCallback((changes) => {
    setParams((current) => {
      const next = new URLSearchParams(current);
      Object.entries(changes).forEach(([key, value]) => {
        if (value) next.set(key, value);
        else next.delete(key);
      });
      return next;
    }, { replace: true, preventScrollReset: true });
  }, [setParams]);

  const applySearch = useCallback((text) => {
    const next = text.trim();
    appliedQueryRef.current = next;
    applyFilters({ q: next });
  }, [applyFilters]);

  // Typing updates the URL after a pause, which keeps results shareable and Back working.
  useEffect(() => {
    if (searchText.trim() === query) return undefined;
    const timer = window.setTimeout(() => applySearch(searchText), SEARCH_DELAY_MS);
    return () => window.clearTimeout(timer);
  }, [searchText, query, applySearch]);

  // Follow the URL when something other than this input changed it, such as the Back button.
  useEffect(() => {
    if (query === appliedQueryRef.current) return;
    appliedQueryRef.current = query;
    setSearchText(query);
  }, [query]);

  useEffect(() => {
    const controller = new AbortController();
    farmsApi.categories({ latitude, longitude }, controller.signal)
      .then(({ data }) => {
        if (!controller.signal.aborted) setCategories(data);
      })
      .catch(() => {
        // Search and the farm list still work without category shortcuts.
        if (!controller.signal.aborted) setCategories([]);
      });
    return () => controller.abort();
  }, [latitude, longitude]);

  useEffect(() => {
    if (hash) document.getElementById(hash.slice(1))?.scrollIntoView();
  }, [hash]);

  const clearFilters = () => {
    appliedQueryRef.current = "";
    setSearchText("");
    applyFilters({ q: "", category: "" });
  };
  const submitSearch = () => {
    applySearch(searchText);
    document.getElementById("shop")?.scrollIntoView();
  };

  const filtered = Boolean(query || category);
  const refreshing = farms.status === "loading";
  const searching = refreshing || searchText.trim() !== query;
  const categoryNames = categories.map((item) => item.name);
  const visibleCategories = category && !categoryNames.includes(category) ? [category, ...categoryNames] : categoryNames;

  return (
    <StorefrontLayout
      location={location}
      onLocationSelect={selectLocation}
      locationOpen={locationOpen}
      onLocationOpenChange={setLocationOpen}
      search={searchText}
      onSearchChange={setSearchText}
      onSearchSubmit={submitSearch}
      onOrderPlaced={farms.reload}
    >
      <section className="market-hero">
        <div className="market-hero-copy">
          <p className="eyebrow"><span className="eyebrow-line" /> A LITTLE CLOSER TO THE SOURCE</p>
          <h1>From good soil to <em>your table.</em></h1>
          <p>Choose where you’d like your produce delivered, then shop directly from the farms that serve you.</p>
          <form className="market-search" role="search" onSubmit={(event) => { event.preventDefault(); submitSearch(); }}>
            <button type="button" className="market-search-location" onClick={() => setLocationOpen(true)} aria-label={location ? `Change delivery location, currently ${location.label}` : "Choose delivery location"}>
              <MapPin size={18} aria-hidden="true" />
              <span>{location ? location.label : "Choose location"}</span>
              <ChevronDown size={16} aria-hidden="true" />
            </button>
            <label className="market-search-field">
              <Search size={18} aria-hidden="true" />
              <span className="sr-only">Search for a farm, produce or category</span>
              <input
                type="search"
                value={searchText}
                onChange={(event) => setSearchText(event.target.value)}
                placeholder="Farm, produce or category"
                maxLength={80}
                autoComplete="off"
              />
              {searching && searchText.trim() && <LoaderCircle className="location-spinner" size={17} aria-hidden="true" />}
              {searchText && (
                <button type="button" className="market-search-clear" onClick={() => { setSearchText(""); applySearch(""); }} aria-label="Clear search"><X size={16} /></button>
              )}
            </label>
          </form>
        </div>
        <img className="market-hero-image" src="https://images.unsplash.com/photo-1500382017468-9049fed747ef?auto=format&fit=crop&w=1400&q=90" alt="Golden evening light over a lush farm field" />
      </section>

      <section className="market-section" id="shop" aria-labelledby="farm-results-title">
        <div className="farm-results-heading">
          <div>
            <h2 id="farm-results-title">
              {location ? <>Farms delivering to <em>{location.label}</em></> : <>Farms on <em>FarmFresh</em></>}
            </h2>
            <p role="status">
              {farms.status === "error" ? "" : refreshing ? "Finding farms…" : `${farms.totalItems} ${farms.totalItems === 1 ? "farm" : "farms"}${query ? ` matching “${query}”` : ""}${category ? ` with ${describeCategory(category).name.toLowerCase()} in stock` : ""}`}
            </p>
          </div>
        </div>

        {!location && (
          <div className="location-prompt">
            <MapPin size={20} aria-hidden="true" />
            <p><strong>Where should we deliver?</strong> Choose a location to see only the farms that can reach you.</p>
            <button type="button" className="button button-dark" onClick={() => setLocationOpen(true)}>Choose location</button>
          </div>
        )}

        {visibleCategories.length > 0 && (
          <div className="category-row farm-category-row" role="group" aria-label="Filter farms by category">
            <button type="button" className={`category-chip${category ? "" : " active"}`} aria-pressed={!category} onClick={() => applyFilters({ category: "" })}>
              <span aria-hidden="true">🌱</span>All farms
            </button>
            {visibleCategories.map((name) => {
              const { name: label, icon } = describeCategory(name);
              return (
                <button type="button" key={name} className={`category-chip${category === name ? " active" : ""}`} aria-pressed={category === name} onClick={() => applyFilters({ category: category === name ? "" : name })}>
                  <span aria-hidden="true">{icon}</span>{label}
                </button>
              );
            })}
          </div>
        )}

        {farms.status === "error" ? (
          <div className="no-results" role="alert">
            <h3>We couldn’t load farms</h3>
            <p>{farms.error?.response?.data?.message || "Check your connection and try again."}</p>
            <button type="button" className="button button-dark" onClick={farms.reload}>Try again</button>
          </div>
        ) : !refreshing && farms.items.length === 0 ? (
          <div className="no-results">
            <Sprout size={28} aria-hidden="true" />
            {filtered ? (
              <>
                <h3>No farms match your search</h3>
                <p>{location ? `No farm delivering to ${location.label} has this right now.` : "Try another farm, produce or category."}</p>
                <button type="button" className="button button-dark" onClick={clearFilters}>Show all farms</button>
              </>
            ) : (
              <>
                <h3>{location ? "No farms deliver here yet" : "No farms are listed yet"}</h3>
                <p>{location ? `None of our farms can reach ${location.label} at the moment.` : "Approved farms appear here once they join."}</p>
                {location && <button type="button" className="button button-dark" onClick={() => setLocationOpen(true)}>Try another location</button>}
              </>
            )}
          </div>
        ) : (
          <>
            <div className={`farm-grid${refreshing && farms.items.length ? " is-refreshing" : ""}`} aria-busy={refreshing}>
              {farms.items.length === 0
                ? <FarmCardSkeletons />
                : farms.items.map((farm) => <FarmCard key={farm.id} farm={farm} hasLocation={Boolean(location)} />)}
            </div>
            {farms.error && <p className="load-more-error" role="alert">We couldn’t load more farms. Please try again.</p>}
            {farms.hasMore && !refreshing && (
              <button type="button" className="button load-more" onClick={farms.loadMore} disabled={farms.status === "loading-more"}>
                {farms.status === "loading-more" ? "Loading…" : "Show more farms"}
              </button>
            )}
          </>
        )}
      </section>

      <section className="values-strip" id="how-it-works">
        <div><span className="value-icon"><Sprout size={19} /></span><p><strong>Grown with intention</strong><span>Real farms, real people</span></p></div>
        <div><span className="value-icon"><Clock3 size={19} /></span><p><strong>Picked in season</strong><span>Freshness has a calendar</span></p></div>
        <div><span className="value-icon"><Truck size={19} /></span><p><strong>Delivered with care</strong><span>Shorter trips, happier food</span></p></div>
      </section>

      <section className="farm-feature" id="farms">
        <div className="farm-feature-image">
          <img src="https://images.unsplash.com/photo-1500382017468-9049fed747ef?auto=format&fit=crop&w=1200&q=85" alt="Rows of crops growing in a farm field" loading="lazy" />
          <span className="image-stamp"><Sprout size={17} /> GROWN NEARBY</span>
        </div>
        <div className="farm-feature-copy">
          <p className="eyebrow"><span className="eyebrow-line" /> PEOPLE BEFORE PRODUCE</p>
          <h2>Good food starts<br />with <em>good people.</em></h2>
          <p>Every farm here has a name, a face, and a way of doing things we believe in. Get to know your growers, ask the curious questions, and feel a little closer to what’s on your plate.</p>
          <a className="button button-dark" href="#shop">Browse farms <ArrowRight size={16} /></a>
        </div>
      </section>

      <section className="newsletter">
        <div><p className="eyebrow">A NOTE FROM THE FIELDS</p><h2>Good things grow <em>in good company.</em></h2><p>Seasonal notes, new farm friends, and the occasional very good tomato.</p></div>
        <form onSubmit={(event) => { event.preventDefault(); event.currentTarget.reset(); window.alert("Thanks for joining us. Newsletter signup will be available soon."); }}>
          <label className="sr-only" htmlFor="newsletter-email">Your email address</label>
          <input id="newsletter-email" type="email" placeholder="Your email address" required />
          <button className="button button-dark" type="submit">Count me in <ArrowRight size={16} /></button>
        </form>
        <span className="newsletter-leaf"><Leaf size={120} strokeWidth={0.8} /></span>
      </section>
    </StorefrontLayout>
  );
}
