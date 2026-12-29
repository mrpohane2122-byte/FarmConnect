CREATE TABLE image_assets (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    product_id UUID REFERENCES products(id) ON DELETE CASCADE,
    farm_id UUID REFERENCES farms(id) ON DELETE CASCADE,
    image_type VARCHAR(20) NOT NULL CHECK (image_type IN ('PRODUCT', 'FARM_COVER', 'FARM_GALLERY')),
    cloudinary_public_id VARCHAR(255) NOT NULL,
    secure_url TEXT NOT NULL,
    uploaded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    display_order INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT image_assets_reference_check CHECK (
        (product_id IS NOT NULL AND farm_id IS NULL)
        OR (product_id IS NULL AND farm_id IS NOT NULL)
    )
);

CREATE UNIQUE INDEX idx_image_assets_product
    ON image_assets(product_id) WHERE image_type = 'PRODUCT';
CREATE UNIQUE INDEX idx_image_assets_farm_cover
    ON image_assets(farm_id) WHERE image_type = 'FARM_COVER';
CREATE INDEX idx_image_assets_farm_gallery
    ON image_assets(farm_id, display_order) WHERE image_type = 'FARM_GALLERY';
