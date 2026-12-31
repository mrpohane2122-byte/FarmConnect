import { useEffect, useRef, useState } from "react";
import { ArrowRight, ArrowUpRight, ChevronDown, MapPin, Menu, Search, ShoppingCart, Sprout, UserRound, X } from "lucide-react";
import { Link } from "react-router-dom";

function Logo() {
  return (
    <Link className="brand" to="/" aria-label="FarmFresh home">
      <span className="brand-mark"><Sprout size={21} strokeWidth={2.35} /></span>
      <span>farm<span>fresh</span></span>
    </Link>
  );
}

export function StorefrontHeader({ cartCount, onCartOpen, search, onSearchChange, onSearchSubmit, location, onLocationOpen }) {
  const searchRef = useRef(null);
  const [menuOpen, setMenuOpen] = useState(false);
  const role = localStorage.getItem("farmconnect-role");
  const profileName = localStorage.getItem("farmconnect-name");
  const accountPath = {
    ADMIN: "/admin/dashboard",
    FARMER: localStorage.getItem("farmconnect-status") === "PENDING_APPROVAL"
      ? "/farmer/pending"
      : "/farmer/dashboard",
    CONSUMER: "/consumer/dashboard",
  }[role];

  useEffect(() => {
    const focusSearch = (event) => {
      if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === "k" && searchRef.current?.offsetParent) {
        event.preventDefault();
        searchRef.current.focus();
      }
    };
    window.addEventListener("keydown", focusSearch);
    return () => window.removeEventListener("keydown", focusSearch);
  }, []);

  return (
    <>
      <div className="announcement">
        <span>Good food travels better when it doesn’t travel far.</span>
        <button type="button" className="announcement-location" onClick={onLocationOpen} aria-label={location ? `Change delivery location, currently ${location.label}` : "Select delivery location"}>
          <MapPin size={13} /> {location ? `Delivering to ${location.label}` : "Select location"} <ChevronDown size={13} />
        </button>
      </div>
      <header className="site-header">
        <div className="header-inner">
          <button
            type="button"
            className="mobile-menu icon-button"
            onClick={() => setMenuOpen(!menuOpen)}
            aria-label="Toggle navigation"
            aria-expanded={menuOpen}
            aria-controls="main-navigation"
          >
            {menuOpen ? <X size={19} /> : <Menu size={19} />}
          </button>
          <Logo />
          <nav id="main-navigation" className={`main-nav${menuOpen ? " nav-open" : ""}`} aria-label="Main navigation">
            <Link to="/#shop" onClick={() => setMenuOpen(false)}>Find a farm</Link>
            <Link to="/#farms" onClick={() => setMenuOpen(false)}>Meet the farmers</Link>
            <Link to="/#how-it-works" onClick={() => setMenuOpen(false)}>Our story</Link>
          </nav>
          <div className="header-actions">
            <form className="header-search" role="search" onSubmit={(event) => { event.preventDefault(); onSearchSubmit?.(); }}>
              <Search size={16} aria-hidden="true" />
              <input ref={searchRef} type="search" value={search} onChange={(event) => onSearchChange(event.target.value)} placeholder="Search farms or produce" aria-label="Search farms or produce" maxLength={80} />
              <span className="search-shortcut" aria-hidden="true">⌘ K</span>
            </form>
            {accountPath ? (
              <>
                <Link to={accountPath} className="account-link profile-link">
                  <UserRound size={15} /> {profileName || "My profile"}
                </Link>
                {role === "CONSUMER" && (
                  <Link to="/consumer/orders" className="header-get-started">My Orders <ArrowRight size={14} /></Link>
                )}
              </>
            ) : (
              <>
                <Link to="/auth" className="account-link">Sign in</Link>
                <Link to="/auth" className="header-get-started">Get started <ArrowRight size={14} /></Link>
              </>
            )}
            <button className="basket-button" onClick={onCartOpen} aria-label={`Open basket with ${cartCount} items`}>
              <ShoppingCart size={17} />
              <span className="basket-label">Basket</span>
              <span className="basket-count">{cartCount}</span>
            </button>
          </div>
        </div>
      </header>
    </>
  );
}

export function StorefrontFooter() {
  return (
    <footer className="site-footer">
      <div className="footer-main">
        <div className="footer-brand"><Logo /><p>Good food, closer to home.<br />A little more human, a lot more local.</p></div>
        <div><p className="footer-heading">EXPLORE</p><Link to="/#shop">Find a farm</Link><Link to="/#farms">The farmers</Link><Link to="/#how-it-works">Our story</Link></div>
        <div><p className="footer-heading">HERE TO HELP</p><a href="mailto:hello@farmfresh.local">Get in touch</a><Link to="/#how-it-works">FAQs</Link><Link to="/#shop">Delivery info</Link></div>
        <div className="footer-social"><p className="footer-heading">FOLLOW THE GOOD</p><span>Good food looks good on you.</span><a href="#top">Instagram <ArrowUpRight size={13} /></a></div>
      </div>
      <div className="footer-bottom">        <span>© {new Date().getFullYear()} FarmFresh. Made with care, close to home.</span><span>Growing better, together <span className="footer-heart">♥</span></span></div>
    </footer>
  );
}
