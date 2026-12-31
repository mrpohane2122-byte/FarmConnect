import { useState } from "react";
import { Check, Heart, MapPin, Plus, Sprout, Star } from "lucide-react";

export default function ProductCard({ product, onAdd, added, unavailableReason = "" }) {
  const [saved, setSaved] = useState(false);
  const stockQuantity = Number(product.stockQuantity);
  const outOfStock = !Number.isFinite(stockQuantity) || stockQuantity <= 0;

  return (
    <article className="product-card">
      <div className="product-image-wrap" style={{ backgroundColor: product.color }}>
        {product.image
          ? <img src={product.image} alt={product.imageAlt} loading="lazy" />
          : <span className="farm-image-placeholder" aria-hidden="true"><Sprout size={36} strokeWidth={1.3} /></span>}
        <span className="product-badge">{product.badge}</span>
        <button
          className={`icon-button favorite-button${saved ? " saved" : ""}`}
          onClick={() => setSaved(!saved)}
          aria-label={`${saved ? "Remove" : "Save"} ${product.name} ${saved ? "from" : "to"} wishlist`}
          aria-pressed={saved}
        >
          <Heart size={17} fill={saved ? "currentColor" : "none"} />
        </button>
      </div>
      <div className="product-info">
        <div className="product-meta">
          {product.rating != null && <span><Star size={13} fill="currentColor" /> {product.rating.toFixed(1)}</span>}
          <span className="product-farm">{product.farm}</span>
        </div>
        <h3>{product.name}</h3>
        <p className="product-location"><MapPin size={13} /> {product.location}</p>
        <div className="product-buy-row">
          <div className="product-price-group">
            <p className="product-price">₹{product.price}<span> / {product.unit}</span></p>
            <small className={`product-stock${outOfStock ? " out-of-stock" : ""}`}>
              {outOfStock ? "Out of stock" : `${stockQuantity} ${product.unit} available`}
            </small>
          </div>
          <button
            className={`add-button${added ? " added" : ""}`}
            onClick={() => onAdd(product)}
            aria-label={`Add ${product.name} to basket`}
            title={unavailableReason || undefined}
            disabled={outOfStock || Boolean(unavailableReason)}
          >
            {added ? <Check size={17} /> : <Plus size={17} />}
          </button>
        </div>
      </div>
    </article>
  );
}
