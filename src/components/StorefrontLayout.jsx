import { useEffect, useRef, useState } from "react";
import { useSelector } from "react-redux";
import { CircleHelp } from "lucide-react";
import { useBasketDelivery } from "../hooks/useBasketDelivery.js";
import CartDrawer from "./CartDrawer.jsx";
import LocationDrawer from "./LocationDrawer.jsx";
import { StorefrontFooter, StorefrontHeader } from "./StorefrontHeader.jsx";

const pinFor = (location) => ({ latitude: location?.lat ?? null, longitude: location?.lng ?? null });

/** Header, basket, location drawer and footer shared by the farm list and farm pages. */
export default function StorefrontLayout({
  children, location, onLocationSelect, locationOpen, onLocationOpenChange,
  search, onSearchChange, onSearchSubmit, onOrderPlaced,
}) {
  const items = useSelector((state) => state.cart.items);
  const cartCount = items.reduce((sum, item) => sum + item.quantity, 0);
  const [cartOpen, setCartOpen] = useState(false);
  // Checkout starts at the chosen location; the shopper can still move the pin to their door.
  const [deliveryPin, setDeliveryPin] = useState(() => pinFor(location));
  const basketDelivery = useBasketDelivery(items, deliveryPin);
  const undeliverableCount = basketDelivery.undeliverableItems.length;
  const backgroundRef = useRef(null);

  useEffect(() => setDeliveryPin(pinFor(location)), [location]);

  useEffect(() => {
    const node = backgroundRef.current;
    if (!node) return undefined;
    node.inert = cartOpen;
    if (cartOpen) node.setAttribute("aria-hidden", "true");
    else node.removeAttribute("aria-hidden");
    return () => {
      node.inert = false;
      node.removeAttribute("aria-hidden");
    };
  }, [cartOpen]);

  return (
    <div className="app-shell">
      <div ref={backgroundRef} className="app-shell-content">
        <StorefrontHeader
          cartCount={cartCount}
          onCartOpen={() => setCartOpen(true)}
          search={search}
          onSearchChange={onSearchChange}
          onSearchSubmit={onSearchSubmit}
          location={location}
          onLocationOpen={() => onLocationOpenChange(true)}
        />
        {undeliverableCount > 0 && (
          <div className="basket-notice" role="status">
            <span>{undeliverableCount === 1 ? "1 basket item" : `${undeliverableCount} basket items`} can’t be delivered to your delivery point.</span>
            <button type="button" onClick={() => setCartOpen(true)}>Review basket</button>
          </div>
        )}
        <main>{children}</main>
        <StorefrontFooter />
        <button className="help-button" aria-label="Help"><CircleHelp size={17} /><span>Need a hand?</span></button>
      </div>
      <CartDrawer
        open={cartOpen}
        onClose={() => setCartOpen(false)}
        items={items}
        location={location}
        onLocationOpen={() => {
          setCartOpen(false);
          onLocationOpenChange(true);
        }}
        onOrderPlaced={onOrderPlaced}
        basketDelivery={basketDelivery}
        deliveryPin={deliveryPin}
        onDeliveryPinChange={setDeliveryPin}
      />
      <LocationDrawer
        open={locationOpen}
        onClose={() => onLocationOpenChange(false)}
        onSelect={onLocationSelect}
      />
    </div>
  );
}
