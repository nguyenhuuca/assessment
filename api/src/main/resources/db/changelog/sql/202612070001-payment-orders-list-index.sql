-- Admin order list (AdminPaymentServiceImpl.listOrders) sorts by created_at DESC, id DESC, filtered by type or not.
-- Without a matching index every page was a seq scan + sort: 78 ms for page 1, 120 ms (sort on disk) for page
-- 6,501 at 65,924 rows (2026-12-07). With these the first pages read 10 index entries.
CREATE INDEX IF NOT EXISTS idx_payment_orders_type_created ON payment_orders (type, created_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_payment_orders_created ON payment_orders (created_at DESC, id DESC);
