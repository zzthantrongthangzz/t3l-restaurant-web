-- Preserve each bank transfer separately from the QR's current payment status.
USE t3l_restaurant;

CREATE TABLE IF NOT EXISTS sepay_transfers (
  id BIGINT NOT NULL AUTO_INCREMENT,
  payment_intent_id BIGINT NOT NULL,
  provider_transaction_id VARCHAR(80) NOT NULL,
  provider_reference VARCHAR(100) NULL,
  amount DECIMAL(16,0) NULL,
  transaction_at DATETIME(6) NULL,
  review_reason VARCHAR(120) NULL,
  resolved_at DATETIME(6) NULL,
  resolved_by VARCHAR(80) NULL,
  resolution_note VARCHAR(300) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_sepay_transfer_provider_tx (provider_transaction_id),
  KEY ix_sepay_transfer_intent (payment_intent_id,id),
  CONSTRAINT fk_sepay_transfer_intent FOREIGN KEY (payment_intent_id) REFERENCES payment_intents(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT IGNORE INTO sepay_transfers(payment_intent_id, provider_transaction_id, provider_reference, amount, transaction_at, review_reason)
SELECT id, provider_transaction_id, provider_reference,
  CASE WHEN status = 'REVIEW_REQUIRED' THEN NULL ELSE amount END, transaction_at, review_reason
FROM payment_intents
WHERE provider_transaction_id IS NOT NULL;
