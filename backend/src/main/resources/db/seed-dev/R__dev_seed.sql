-- DEV ONLY — synthetic sample catalogue for local development. Loaded only by the `dev` profile.
-- Every value here is a PLACEHOLDER: product names, prices, GST rates, HSN codes, FSSAI numbers and
-- manufacturer details are invented and must not be used in production. No health claims, no reviews.
-- Idempotent (ON CONFLICT DO NOTHING); Flyway re-runs it only when this file changes.

-- ---------------------------------------------------------------- categories
INSERT INTO categories (id, parent_id, name, slug, description, sort_order) VALUES
 ('00000000-0000-7000-8001-000000000001', NULL, 'Ghee', 'ghee', 'Sample ghee range', 1),
 ('00000000-0000-7000-8001-000000000002', NULL, 'Honey', 'honey', 'Sample honey range', 2),
 ('00000000-0000-7000-8001-000000000003', NULL, 'Pickles', 'pickles', 'Sample pickles', 3),
 ('00000000-0000-7000-8001-000000000004', '00000000-0000-7000-8001-000000000003', 'Veg pickles', 'veg-pickles', NULL, 1),
 ('00000000-0000-7000-8001-000000000005', '00000000-0000-7000-8001-000000000003', 'Non-veg pickles', 'non-veg-pickles', NULL, 2),
 ('00000000-0000-7000-8001-000000000006', NULL, 'Cold-pressed oils', 'cold-pressed-oils', 'Sample oils', 4),
 ('00000000-0000-7000-8001-000000000007', NULL, 'Dry fruits & nuts', 'dry-fruits-nuts', 'Sample dry fruits', 5)
ON CONFLICT (id) DO NOTHING;

-- ---------------------------------------------------------------- products
-- columns: id, category, name, slug, short description, status, featured, hsn (placeholder), gst (placeholder),
--          ingredients, allergens, storage, shelf life, veg mark
INSERT INTO products (id, category_id, name, slug, short_description, description, status, featured, hsn_code,
                      gst_rate, ingredients, allergens, storage_instructions, shelf_life_days, veg_mark,
                      manufacturer_name, manufacturer_address, fssai_license_no, published_at, nutrition) VALUES
 ('00000000-0000-7000-8002-000000000001', '00000000-0000-7000-8001-000000000001', 'Sample A2 Cow Ghee', 'sample-a2-cow-ghee',
  'Sample ghee for development.', 'Placeholder description for the development catalogue.', 'ACTIVE', true, '0405', 5.00,
  'Cow milk fat', '{milk}', 'Store in a cool, dry place. Use a dry spoon.', 270, 'VEG',
  'Sample Foods Pvt Ltd (placeholder)', 'Placeholder address, Hyderabad, Telangana 500001', '00000000000000', now(),
  '{"basis":"per 100 g","rows":[{"name":"Energy","value":"0","unit":"kcal"},{"name":"Total fat","value":"0","unit":"g"}]}'),
 ('00000000-0000-7000-8002-000000000002', '00000000-0000-7000-8001-000000000001', 'Sample Buffalo Ghee', 'sample-buffalo-ghee',
  'Sample ghee for development.', NULL, 'ACTIVE', false, '0405', 5.00,
  'Buffalo milk fat', '{milk}', 'Store in a cool, dry place.', 270, 'VEG',
  'Sample Foods Pvt Ltd (placeholder)', 'Placeholder address, Hyderabad, Telangana 500001', '00000000000000', now(), NULL),
 ('00000000-0000-7000-8002-000000000003', '00000000-0000-7000-8001-000000000002', 'Sample Wild Forest Honey', 'sample-wild-forest-honey',
  'Sample honey for development.', NULL, 'ACTIVE', true, '0409', 5.00,
  'Honey', '{}', 'Store at room temperature. Crystallisation is natural.', 540, 'VEG',
  'Sample Foods Pvt Ltd (placeholder)', 'Placeholder address, Hyderabad, Telangana 500001', '00000000000000', now(), NULL),
 ('00000000-0000-7000-8002-000000000004', '00000000-0000-7000-8001-000000000002', 'Sample Multiflora Honey', 'sample-multiflora-honey',
  'Sample honey (out of stock in the dev data).', NULL, 'ACTIVE', false, '0409', 5.00,
  'Honey', '{}', 'Store at room temperature.', 540, 'VEG',
  'Sample Foods Pvt Ltd (placeholder)', 'Placeholder address, Hyderabad, Telangana 500001', '00000000000000', now(), NULL),
 ('00000000-0000-7000-8002-000000000005', '00000000-0000-7000-8001-000000000004', 'Sample Mango Pickle', 'sample-mango-pickle',
  'Sample pickle for development.', NULL, 'ACTIVE', true, '2001', 5.00,
  'Raw mango, gingelly oil, chilli powder, salt, mustard, fenugreek, garlic', '{mustard,sesame}',
  'Refrigerate after opening. Use a dry spoon.', 180, 'VEG',
  'Sample Foods Pvt Ltd (placeholder)', 'Placeholder address, Hyderabad, Telangana 500001', '00000000000000', now(), NULL),
 ('00000000-0000-7000-8002-000000000006', '00000000-0000-7000-8001-000000000004', 'Sample Gongura Pickle', 'sample-gongura-pickle',
  'Sample pickle (low stock in the dev data).', NULL, 'ACTIVE', false, '2001', 5.00,
  'Gongura leaves, groundnut oil, chilli, salt, garlic', '{peanut}', 'Refrigerate after opening.', 120, 'VEG',
  'Sample Foods Pvt Ltd (placeholder)', 'Placeholder address, Hyderabad, Telangana 500001', '00000000000000', now(), NULL),
 ('00000000-0000-7000-8002-000000000007', '00000000-0000-7000-8001-000000000005', 'Sample Chicken Pickle', 'sample-chicken-pickle',
  'Sample non-veg pickle for development.', NULL, 'ACTIVE', false, '1602', 5.00,
  'Chicken, groundnut oil, chilli, salt, ginger, garlic, spices', '{peanut}', 'Refrigerate after opening.', 90, 'NON_VEG',
  'Sample Foods Pvt Ltd (placeholder)', 'Placeholder address, Hyderabad, Telangana 500001', '00000000000000', now(), NULL),
 ('00000000-0000-7000-8002-000000000008', '00000000-0000-7000-8001-000000000006', 'Sample Groundnut Oil (Cold-pressed)', 'sample-groundnut-oil',
  'Sample oil for development.', NULL, 'ACTIVE', false, '1508', 5.00,
  'Groundnut', '{peanut}', 'Store away from sunlight.', 180, 'VEG',
  'Sample Foods Pvt Ltd (placeholder)', 'Placeholder address, Hyderabad, Telangana 500001', '00000000000000', now(), NULL),
 ('00000000-0000-7000-8002-000000000009', '00000000-0000-7000-8001-000000000006', 'Sample Coconut Oil (Cold-pressed)', 'sample-coconut-oil',
  'Sample oil for development.', NULL, 'ACTIVE', false, '1513', 5.00,
  'Coconut', '{}', 'May solidify below 24 °C.', 365, 'VEG',
  'Sample Foods Pvt Ltd (placeholder)', 'Placeholder address, Hyderabad, Telangana 500001', '00000000000000', now(), NULL),
 ('00000000-0000-7000-8002-000000000010', '00000000-0000-7000-8001-000000000007', 'Sample Almonds', 'sample-almonds',
  'Sample nuts for development.', NULL, 'ACTIVE', false, '0802', 5.00,
  'Almonds', '{tree nuts}', 'Store in an airtight container.', 270, 'VEG',
  'Sample Foods Pvt Ltd (placeholder)', 'Placeholder address, Hyderabad, Telangana 500001', '00000000000000', now(), NULL),
 ('00000000-0000-7000-8002-000000000011', '00000000-0000-7000-8001-000000000007', 'Sample Cashews (draft)', 'sample-cashews',
  'Draft product: not visible in the store.', NULL, 'DRAFT', false, '0801', NULL,
  NULL, '{tree nuts}', NULL, NULL, 'VEG', NULL, NULL, NULL, NULL, NULL)
ON CONFLICT (id) DO NOTHING;

-- ---------------------------------------------------------------- variants (placeholder prices, INR)
INSERT INTO product_variants (id, product_id, sku, name, net_quantity_value, net_quantity_unit, mrp, price,
                              weight_grams, low_stock_threshold, sort_order) VALUES
 ('00000000-0000-7000-8003-000000000001', '00000000-0000-7000-8002-000000000001', 'GHEE-A2-250', '250 ml', 250, 'ML', 499.00, 450.00, 320, 5, 1),
 ('00000000-0000-7000-8003-000000000002', '00000000-0000-7000-8002-000000000001', 'GHEE-A2-500', '500 ml', 500, 'ML', 949.00, 849.00, 600, 5, 2),
 ('00000000-0000-7000-8003-000000000003', '00000000-0000-7000-8002-000000000001', 'GHEE-A2-1000', '1 litre', 1, 'L', 1799.00, 1599.00, 1150, 5, 3),
 ('00000000-0000-7000-8003-000000000004', '00000000-0000-7000-8002-000000000002', 'GHEE-BUF-500', '500 ml', 500, 'ML', 799.00, 749.00, 600, 5, 1),
 ('00000000-0000-7000-8003-000000000005', '00000000-0000-7000-8002-000000000002', 'GHEE-BUF-1000', '1 litre', 1, 'L', 1499.00, 1399.00, 1150, 5, 2),
 ('00000000-0000-7000-8003-000000000006', '00000000-0000-7000-8002-000000000003', 'HONEY-WILD-250', '250 g', 250, 'G', 349.00, 299.00, 330, 5, 1),
 ('00000000-0000-7000-8003-000000000007', '00000000-0000-7000-8002-000000000003', 'HONEY-WILD-500', '500 g', 500, 'G', 649.00, 579.00, 620, 5, 2),
 ('00000000-0000-7000-8003-000000000008', '00000000-0000-7000-8002-000000000004', 'HONEY-MULTI-500', '500 g', 500, 'G', 449.00, 399.00, 620, 5, 1),
 ('00000000-0000-7000-8003-000000000009', '00000000-0000-7000-8002-000000000005', 'PKL-MANGO-250', '250 g', 250, 'G', 249.00, 229.00, 320, 5, 1),
 ('00000000-0000-7000-8003-000000000010', '00000000-0000-7000-8002-000000000005', 'PKL-MANGO-500', '500 g', 500, 'G', 449.00, 419.00, 600, 5, 2),
 ('00000000-0000-7000-8003-000000000011', '00000000-0000-7000-8002-000000000006', 'PKL-GONGURA-250', '250 g', 250, 'G', 249.00, 229.00, 320, 5, 1),
 ('00000000-0000-7000-8003-000000000012', '00000000-0000-7000-8002-000000000007', 'PKL-CHICKEN-250', '250 g', 250, 'G', 499.00, 459.00, 320, 5, 1),
 ('00000000-0000-7000-8003-000000000013', '00000000-0000-7000-8002-000000000008', 'OIL-GNUT-1000', '1 litre', 1, 'L', 399.00, 359.00, 980, 5, 1),
 ('00000000-0000-7000-8003-000000000014', '00000000-0000-7000-8002-000000000008', 'OIL-GNUT-5000', '5 litres', 5, 'L', 1899.00, 1749.00, 4800, 3, 2),
 ('00000000-0000-7000-8003-000000000015', '00000000-0000-7000-8002-000000000009', 'OIL-COCO-500', '500 ml', 500, 'ML', 299.00, 279.00, 520, 5, 1),
 ('00000000-0000-7000-8003-000000000016', '00000000-0000-7000-8002-000000000010', 'DRY-ALMOND-250', '250 g', 250, 'G', 399.00, 349.00, 270, 5, 1),
 ('00000000-0000-7000-8003-000000000017', '00000000-0000-7000-8002-000000000010', 'DRY-ALMOND-500', '500 g', 500, 'G', 769.00, 679.00, 530, 5, 2),
 ('00000000-0000-7000-8003-000000000018', '00000000-0000-7000-8002-000000000011', 'DRY-CASHEW-250', '250 g', 250, 'G', 449.00, 399.00, 270, 5, 1)
ON CONFLICT (id) DO NOTHING;

-- ---------------------------------------------------------------- stock batches (dates relative to first run)
-- HONEY-MULTI-500 has no stock (out-of-stock demo); PKL-GONGURA-250 has 3 (low-stock demo);
-- GHEE-A2-250 has an extra short-dated batch that is not sellable (inside the minimum shelf life).
INSERT INTO inventory_batches (id, variant_id, batch_code, manufactured_on, best_before, received_on,
                               qty_received, qty_on_hand) VALUES
 ('00000000-0000-7000-8004-000000000001', '00000000-0000-7000-8003-000000000001', 'DEV-G250-A', current_date - 30, current_date + 240, current_date - 25, 40, 40),
 ('00000000-0000-7000-8004-000000000002', '00000000-0000-7000-8003-000000000001', 'DEV-G250-OLD', current_date - 250, current_date + 10, current_date - 245, 6, 6),
 ('00000000-0000-7000-8004-000000000003', '00000000-0000-7000-8003-000000000002', 'DEV-G500-A', current_date - 30, current_date + 240, current_date - 25, 30, 30),
 ('00000000-0000-7000-8004-000000000004', '00000000-0000-7000-8003-000000000002', 'DEV-G500-B', current_date - 5, current_date + 265, current_date - 2, 20, 20),
 ('00000000-0000-7000-8004-000000000005', '00000000-0000-7000-8003-000000000003', 'DEV-G1000-A', current_date - 20, current_date + 250, current_date - 15, 15, 15),
 ('00000000-0000-7000-8004-000000000006', '00000000-0000-7000-8003-000000000004', 'DEV-B500-A', current_date - 20, current_date + 250, current_date - 15, 25, 25),
 ('00000000-0000-7000-8004-000000000007', '00000000-0000-7000-8003-000000000005', 'DEV-B1000-A', current_date - 20, current_date + 250, current_date - 15, 10, 10),
 ('00000000-0000-7000-8004-000000000008', '00000000-0000-7000-8003-000000000006', 'DEV-HW250-A', current_date - 60, current_date + 480, current_date - 50, 50, 50),
 ('00000000-0000-7000-8004-000000000009', '00000000-0000-7000-8003-000000000007', 'DEV-HW500-A', current_date - 60, current_date + 480, current_date - 50, 35, 35),
 ('00000000-0000-7000-8004-000000000010', '00000000-0000-7000-8003-000000000009', 'DEV-PM250-A', current_date - 15, current_date + 165, current_date - 10, 60, 60),
 ('00000000-0000-7000-8004-000000000011', '00000000-0000-7000-8003-000000000010', 'DEV-PM500-A', current_date - 15, current_date + 165, current_date - 10, 40, 40),
 ('00000000-0000-7000-8004-000000000012', '00000000-0000-7000-8003-000000000011', 'DEV-PG250-A', current_date - 15, current_date + 105, current_date - 10, 3, 3),
 ('00000000-0000-7000-8004-000000000013', '00000000-0000-7000-8003-000000000012', 'DEV-PC250-A', current_date - 7, current_date + 83, current_date - 5, 20, 20),
 ('00000000-0000-7000-8004-000000000014', '00000000-0000-7000-8003-000000000013', 'DEV-OG1-A', current_date - 20, current_date + 160, current_date - 15, 45, 45),
 ('00000000-0000-7000-8004-000000000015', '00000000-0000-7000-8003-000000000014', 'DEV-OG5-A', current_date - 20, current_date + 160, current_date - 15, 8, 8),
 ('00000000-0000-7000-8004-000000000016', '00000000-0000-7000-8003-000000000015', 'DEV-OC500-A', current_date - 20, current_date + 345, current_date - 15, 30, 30),
 ('00000000-0000-7000-8004-000000000017', '00000000-0000-7000-8003-000000000016', 'DEV-AL250-A', current_date - 30, current_date + 240, current_date - 25, 40, 40),
 ('00000000-0000-7000-8004-000000000018', '00000000-0000-7000-8003-000000000017', 'DEV-AL500-A', current_date - 30, current_date + 240, current_date - 25, 25, 25)
ON CONFLICT (id) DO NOTHING;

-- matching RECEIPT ledger entries (one per seeded batch)
INSERT INTO inventory_movements (id, batch_id, variant_id, type, qty_delta, qty_after, reason)
SELECT ('00000000-0000-7000-8005-' || substr(b.id::text, 25))::uuid, b.id, b.variant_id, 'RECEIPT',
       b.qty_received, b.qty_received, 'Dev seed'
FROM inventory_batches b
WHERE b.id::text LIKE '00000000-0000-7000-8004-%'
ON CONFLICT (id) DO NOTHING;

-- ---------------------------------------------------------------- delivery (placeholder zones and fees)
INSERT INTO serviceable_pincodes (pincode, state_code, city, zone, cod_available, delivery_days_min, delivery_days_max) VALUES
 ('500001', 'TS', 'Hyderabad', 'LOCAL', true, 1, 3),
 ('500003', 'TS', 'Secunderabad', 'LOCAL', true, 1, 3),
 ('500034', 'TS', 'Hyderabad', 'LOCAL', true, 1, 3),
 ('500081', 'TS', 'Hyderabad', 'LOCAL', true, 1, 3),
 ('560001', 'KA', 'Bengaluru', 'REGIONAL', true, 2, 4),
 ('600001', 'TN', 'Chennai', 'REGIONAL', true, 2, 4),
 ('400001', 'MH', 'Mumbai', 'NATIONAL', true, 3, 6),
 ('110001', 'DL', 'New Delhi', 'NATIONAL', true, 3, 6),
 ('744101', 'AN', 'Port Blair', 'NATIONAL', false, 6, 10)
ON CONFLICT (pincode) DO NOTHING;

INSERT INTO delivery_rates (id, zone, min_order_value, fee, cod_fee) VALUES
 ('00000000-0000-7000-8006-000000000001', 'LOCAL', 0, 40.00, 40.00),
 ('00000000-0000-7000-8006-000000000002', 'LOCAL', 499, 0.00, 40.00),
 ('00000000-0000-7000-8006-000000000003', 'REGIONAL', 0, 60.00, 40.00),
 ('00000000-0000-7000-8006-000000000004', 'REGIONAL', 999, 0.00, 40.00),
 ('00000000-0000-7000-8006-000000000005', 'NATIONAL', 0, 90.00, 50.00),
 ('00000000-0000-7000-8006-000000000006', 'NATIONAL', 1499, 0.00, 50.00)
ON CONFLICT (id) DO NOTHING;

-- ---------------------------------------------------------------- sample coupons
INSERT INTO coupons (id, code, description, type, value, max_discount, min_order_value, starts_at,
                     usage_limit_per_user, first_order_only, applicable_category_ids) VALUES
 ('00000000-0000-7000-8007-000000000001', 'WELCOME10', '10% off your first order (max ₹150)', 'PERCENT', 10, 150, 0, now() - interval '1 day', 1, true, '{}'),
 ('00000000-0000-7000-8007-000000000002', 'FLAT100', '₹100 off orders of ₹999 or more', 'FLAT', 100, NULL, 999, now() - interval '1 day', 3, false, '{}'),
 ('00000000-0000-7000-8007-000000000003', 'FREESHIP', 'Free delivery', 'FREE_SHIPPING', 0, NULL, 0, now() - interval '1 day', 5, false, '{}'),
 ('00000000-0000-7000-8007-000000000004', 'GHEE15', '15% off ghee', 'PERCENT', 15, NULL, 0, now() - interval '1 day', 2, false, '{00000000-0000-7000-8001-000000000001}')
ON CONFLICT (id) DO NOTHING;
