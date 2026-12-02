-- Apply to an existing T3L schema before running the updated application.
UPDATE restaurant_tables
SET capacity = 30
WHERE capacity <> 30
  AND (table_kind = 'VIP'
       OR (COALESCE(table_kind, '') = '' AND LOWER(table_type) LIKE '%vip%'));
