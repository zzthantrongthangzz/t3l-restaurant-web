-- Cấu trúc MySQL 8.4 hiện tại. Nạp vào database mới.
CREATE DATABASE IF NOT EXISTS t3l_restaurant CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE t3l_restaurant;
SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

CREATE TABLE `admin_activity` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `actor` varchar(80) NOT NULL,
  `operation` varchar(32) NOT NULL,
  `target` varchar(250) NOT NULL,
  `occurred_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_admin_activity_time` (`occurred_at`,`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `app_users` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `username` varchar(80) NOT NULL,
  `password` varchar(100) NOT NULL,
  `role` varchar(30) NOT NULL,
  `enabled` tinyint(1) NOT NULL DEFAULT '1',
  `full_name` varchar(120) DEFAULT NULL,
  `email` varchar(254) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `phone` varchar(30) DEFAULT NULL,
  `verified_phone` varchar(16) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
  `auth_version` bigint NOT NULL DEFAULT '0',
  `archived_at` datetime DEFAULT NULL,
  `email_verified_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `username` (`username`),
  UNIQUE KEY `uk_app_users_email` (`email`),
  UNIQUE KEY `uk_app_users_verified_phone` (`verified_phone`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `cash_sales` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `shift_id` bigint NOT NULL,
  `dish_id` bigint NOT NULL,
  `dish_name` varchar(140) NOT NULL,
  `quantity` int NOT NULL,
  `unit_price` decimal(12,0) NOT NULL,
  `total_amount` decimal(14,0) NOT NULL,
  `payment_method` varchar(20) NOT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `fk_cash_sales_dish` (`dish_id`),
  KEY `idx_cash_sales_shift_method` (`shift_id`,`payment_method`),
  KEY `idx_cash_sales_created_at` (`created_at`),
  CONSTRAINT `fk_cash_sales_dish` FOREIGN KEY (`dish_id`) REFERENCES `dishes` (`id`),
  CONSTRAINT `fk_cash_sales_shift` FOREIGN KEY (`shift_id`) REFERENCES `staff_shifts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `contact_messages` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `version` bigint NOT NULL DEFAULT '0',
  `name` varchar(120) COLLATE utf8mb4_unicode_ci NOT NULL,
  `email` varchar(254) COLLATE utf8mb4_unicode_ci NOT NULL,
  `phone` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `subject` varchar(150) COLLATE utf8mb4_unicode_ci NOT NULL,
  `message` varchar(4000) COLLATE utf8mb4_unicode_ci NOT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'NEW',
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `handled_by` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `admin_note` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_contact_status_created` (`status`,`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `customer_addresses` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `recipient_name` varchar(120) NOT NULL,
  `phone` varchar(30) NOT NULL,
  `street_address` varchar(300) NOT NULL,
  `is_default` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `ix_customer_addresses_user` (`user_id`),
  CONSTRAINT `fk_customer_addresses_user` FOREIGN KEY (`user_id`) REFERENCES `app_users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `customer_profiles` (
  `user_id` bigint NOT NULL,
  `family_name` varchar(120) DEFAULT NULL,
  `given_name` varchar(120) DEFAULT NULL,
  `dietary_preferences` varchar(500) DEFAULT NULL,
  `reservation_email` tinyint(1) NOT NULL DEFAULT '0',
  `order_email` tinyint(1) NOT NULL DEFAULT '0',
  `google_subject` varchar(255) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
  `google_name` varchar(120) DEFAULT NULL,
  `google_email` varchar(254) DEFAULT NULL,
  `avatar_url` varchar(2048) DEFAULT NULL,
  `company_name` varchar(180) DEFAULT NULL,
  `company_tax_code` varchar(30) DEFAULT NULL,
  `company_address` varchar(300) DEFAULT NULL,
  `invoice_email` varchar(254) DEFAULT NULL,
  `booking_notifications` tinyint(1) NOT NULL DEFAULT '0',
  `marketing_opt_in` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`user_id`),
  UNIQUE KEY `uk_customer_profiles_google_subject` (`google_subject`),
  CONSTRAINT `fk_customer_profiles_user` FOREIGN KEY (`user_id`) REFERENCES `app_users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `dining_order_items` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `order_id` bigint NOT NULL,
  `dish_id` bigint NOT NULL,
  `dish_name` varchar(140) NOT NULL,
  `unit_price` decimal(12,0) NOT NULL,
  `quantity` int NOT NULL,
  `note` varchar(120) DEFAULT NULL,
  `cancelled` tinyint(1) NOT NULL DEFAULT '0',
  `preordered` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `ix_dining_items_order` (`order_id`,`id`),
  CONSTRAINT `fk_dining_item_order` FOREIGN KEY (`order_id`) REFERENCES `dining_orders` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `dining_orders` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `reservation_id` bigint NOT NULL,
  `status` varchar(16) NOT NULL,
  `opened_by` varchar(80) NOT NULL,
  `opened_at` datetime(6) NOT NULL,
  `finalized_at` datetime(6) DEFAULT NULL,
  `total_amount` decimal(16,0) DEFAULT NULL,
  `preorder_note` varchar(500) DEFAULT NULL,
  `voucher_code` varchar(32) DEFAULT NULL,
  `voucher_discount` decimal(16,0) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_dining_order_reservation` (`reservation_id`),
  CONSTRAINT `fk_dining_order_reservation` FOREIGN KEY (`reservation_id`) REFERENCES `reservations` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `dining_payments` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `order_id` bigint NOT NULL,
  `shift_id` bigint NOT NULL,
  `amount` decimal(16,0) NOT NULL,
  `payment_method` varchar(20) NOT NULL,
  `transfer_reference` varchar(80) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci DEFAULT NULL,
  `received_by` varchar(80) NOT NULL,
  `paid_at` datetime(6) NOT NULL,
  `deposit_applied` decimal(16,0) NOT NULL DEFAULT '0',
  `is_demo` tinyint(1) NOT NULL DEFAULT '0',
  `cash_refund_shift_id` bigint DEFAULT NULL,
  `cash_refund_amount` decimal(16,0) DEFAULT NULL,
  `cash_refunded_by` varchar(80) DEFAULT NULL,
  `cash_refunded_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_dining_payment_order` (`order_id`),
  UNIQUE KEY `uk_dining_payment_transfer` (`transfer_reference`),
  KEY `ix_dining_payment_shift` (`shift_id`,`paid_at`),
  KEY `ix_dining_payment_refund_shift` (`cash_refund_shift_id`,`cash_refunded_at`),
  CONSTRAINT `fk_dining_payment_order` FOREIGN KEY (`order_id`) REFERENCES `dining_orders` (`id`),
  CONSTRAINT `fk_dining_payment_shift` FOREIGN KEY (`shift_id`) REFERENCES `staff_shifts` (`id`),
  CONSTRAINT `fk_dining_payment_refund_shift` FOREIGN KEY (`cash_refund_shift_id`) REFERENCES `staff_shifts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `dishes` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(140) NOT NULL,
  `description` varchar(1000) NOT NULL,
  `price` decimal(12,0) NOT NULL,
  `image_url` varchar(500) DEFAULT NULL,
  `image_public_id` varchar(255) DEFAULT NULL,
  `dietary_label` varchar(80) DEFAULT NULL,
  `category_name` varchar(80) NOT NULL,
  `available` tinyint(1) NOT NULL DEFAULT '1',
  `published` tinyint(1) NOT NULL DEFAULT '1',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_dishes_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `employee_activity` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `actor` varchar(80) NOT NULL,
  `actor_id` bigint DEFAULT NULL,
  `actor_role` varchar(16) NOT NULL,
  `operation` varchar(80) NOT NULL,
  `target_type` varchar(32) NOT NULL,
  `target_id` bigint DEFAULT NULL,
  `target_label` varchar(250) NOT NULL,
  `details` varchar(500) DEFAULT NULL,
  `occurred_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_employee_activity_time` (`occurred_at`,`id`),
  KEY `ix_employee_activity_actor_time` (`actor`,`occurred_at`,`id`),
  KEY `ix_employee_activity_target` (`target_type`,`target_id`,`occurred_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `payment_intents` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `payment_code` varchar(12) NOT NULL,
  `payment_type` varchar(16) NOT NULL,
  `reservation_id` bigint DEFAULT NULL,
  `order_id` bigint DEFAULT NULL,
  `amount` decimal(16,0) NOT NULL,
  `status` varchar(24) NOT NULL DEFAULT 'PENDING',
  `is_demo` tinyint(1) NOT NULL DEFAULT '0',
  `provider_transaction_id` varchar(80) DEFAULT NULL,
  `provider_reference` varchar(100) DEFAULT NULL,
  `received_account` varchar(80) DEFAULT NULL,
  `transaction_content` varchar(255) DEFAULT NULL,
  `transaction_at` datetime DEFAULT NULL,
  `review_reason` varchar(120) DEFAULT NULL,
  `created_at` datetime NOT NULL,
  `expires_at` datetime NOT NULL,
  `received_at` datetime DEFAULT NULL,
  `applied_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_payment_intent_code` (`payment_code`),
  UNIQUE KEY `uk_payment_intent_provider_tx` (`provider_transaction_id`),
  KEY `ix_payment_intent_reservation` (`reservation_id`,`payment_type`,`id`),
  KEY `ix_payment_intent_order` (`order_id`,`payment_type`,`id`),
  KEY `ix_payment_intent_poll` (`status`,`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `payment_reference_claims` (
  `reference_code` varchar(80) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL,
  `purpose` varchar(16) NOT NULL,
  `record_id` bigint NOT NULL,
  PRIMARY KEY (`reference_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `reservation_change_requests` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `reservation_id` bigint NOT NULL,
  `request_type` varchar(16) NOT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'PENDING',
  `original_date` date NOT NULL,
  `original_time` time NOT NULL,
  `original_guests` int NOT NULL,
  `original_area` varchar(40) DEFAULT NULL,
  `requested_date` date DEFAULT NULL,
  `requested_time` time DEFAULT NULL,
  `requested_guests` int DEFAULT NULL,
  `requested_area` varchar(40) DEFAULT NULL,
  `reason` varchar(500) DEFAULT NULL,
  `created_at` datetime NOT NULL,
  `reviewed_at` datetime DEFAULT NULL,
  `reviewed_by` varchar(80) DEFAULT NULL,
  `review_note` varchar(500) DEFAULT NULL,
  `pending_reservation_id` bigint GENERATED ALWAYS AS ((case when (`status` = _utf8mb4'PENDING') then `reservation_id` else NULL end)) STORED,
  `preorder_payload` text,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_change_request_pending` (`pending_reservation_id`),
  KEY `idx_change_request_history` (`reservation_id`,`created_at`),
  KEY `idx_change_request_queue` (`status`,`created_at`),
  CONSTRAINT `fk_change_request_reservation` FOREIGN KEY (`reservation_id`) REFERENCES `reservations` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `reservation_emails` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `reservation_id` bigint NOT NULL,
  `event_key` varchar(100) NOT NULL,
  `kind` varchar(32) NOT NULL,
  `recipient` varchar(254) DEFAULT NULL,
  `guest_name` varchar(120) NOT NULL,
  `booking_code` varchar(20) NOT NULL,
  `starts_at` datetime(6) NOT NULL,
  `guest_count` int NOT NULL,
  `area` varchar(40) NOT NULL,
  `booking_status` varchar(40) NOT NULL,
  `review_note` varchar(500) DEFAULT NULL,
  `status` varchar(32) NOT NULL,
  `attempts` int NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `next_attempt_at` datetime(6) DEFAULT NULL,
  `last_attempt_at` datetime(6) DEFAULT NULL,
  `completed_at` datetime(6) DEFAULT NULL,
  `last_error` varchar(80) DEFAULT NULL,
  `deposit_summary` varchar(400) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_reservation_email_event` (`event_key`),
  KEY `ix_reservation_emails_ready` (`status`,`next_attempt_at`,`id`),
  KEY `ix_reservation_emails_booking` (`reservation_id`,`id`),
  KEY `ix_reservation_emails_in_progress` (`status`,`last_attempt_at`),
  CONSTRAINT `fk_reservation_emails_reservation` FOREIGN KEY (`reservation_id`) REFERENCES `reservations` (`id`) ON DELETE CASCADE,
  CONSTRAINT `chk_reservation_email_kind` CHECK ((`kind` in (_latin1'RECEIVED',_latin1'CONFIRMED',_latin1'REJECTED',_latin1'CANCELLED',_latin1'RESCHEDULED',_latin1'CANCELLATION_APPROVED',_latin1'CHANGE_DECLINED',_latin1'CANCELLATION_DECLINED',_latin1'NO_SHOW',_latin1'DEPOSIT_VERIFIED',_latin1'DEPOSIT_REJECTED',_latin1'DEPOSIT_REFUNDED',_latin1'DEPOSIT_EXPIRED',_latin1'DEPOSIT_APPLIED',_latin1'PREORDER_CHANGED',_latin1'PREORDER_DECLINED',_latin1'PREORDER_UNAVAILABLE'))),
  CONSTRAINT `chk_reservation_email_status` CHECK ((`status` in (_latin1'PENDING',_latin1'SENDING',_latin1'RETRY',_latin1'SENT',_latin1'FAILED',_latin1'DELIVERY_UNKNOWN',_latin1'SKIPPED_NO_RECIPIENT',_latin1'SKIPPED_NO_SMTP')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `reservation_events` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `reservation_id` bigint NOT NULL,
  `actor` varchar(80) NOT NULL,
  `description` varchar(500) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_reservation_events_history` (`reservation_id`,`id`),
  CONSTRAINT `fk_reservation_event_booking` FOREIGN KEY (`reservation_id`) REFERENCES `reservations` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `reservations` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `code` varchar(20) NOT NULL,
  `guest_name` varchar(120) NOT NULL,
  `guest_phone` varchar(30) NOT NULL,
  `guest_email` varchar(254) DEFAULT NULL,
  `table_id` bigint DEFAULT NULL,
  `reservation_date` date NOT NULL,
  `reservation_time` time NOT NULL,
  `ends_at` datetime DEFAULT NULL,
  `guest_count` int NOT NULL,
  `preferred_area` varchar(40) DEFAULT NULL,
  `requested_table_kind` varchar(10) DEFAULT NULL,
  `note` varchar(500) DEFAULT NULL,
  `consent_accepted` tinyint(1) NOT NULL,
  `status` varchar(32) NOT NULL DEFAULT 'PENDING_CONFIRMATION',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `customer_id` bigint DEFAULT NULL,
  `checked_in_at` datetime(6) DEFAULT NULL,
  `seated_at` datetime(6) DEFAULT NULL,
  `completed_at` datetime(6) DEFAULT NULL,
  `service_shift_id` bigint DEFAULT NULL,
  `deposit_amount` decimal(16,0) NOT NULL DEFAULT '0',
  `deposit_status` varchar(32) NOT NULL DEFAULT 'NOT_REQUIRED',
  `deposit_reference` varchar(80) DEFAULT NULL,
  `deposit_paid` decimal(16,0) NOT NULL DEFAULT '0',
  `deposit_submitted_amount` decimal(16,0) DEFAULT NULL,
  `deposit_due_at` datetime DEFAULT NULL,
  `deposit_review_due_at` datetime DEFAULT NULL,
  `deposit_refund` decimal(16,0) NOT NULL DEFAULT '0',
  `deposit_refunded` decimal(16,0) NOT NULL DEFAULT '0',
  `deposit_retained` decimal(16,0) NOT NULL DEFAULT '0',
  `deposit_closed_at` datetime DEFAULT NULL,
  `deposit_demo` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `code` (`code`),
  KEY `idx_reservations_schedule` (`reservation_date`,`status`),
  KEY `idx_reservations_table_date` (`table_id`,`reservation_date`,`status`),
  KEY `ix_reservations_customer_schedule` (`customer_id`,`reservation_date`,`reservation_time`),
  KEY `fk_reservations_service_shift` (`service_shift_id`),
  KEY `ix_reservation_deposit_deadline` (`status`,`deposit_status`,`deposit_due_at`,`deposit_review_due_at`),
  CONSTRAINT `fk_reservations_customer` FOREIGN KEY (`customer_id`) REFERENCES `app_users` (`id`),
  CONSTRAINT `fk_reservations_service_shift` FOREIGN KEY (`service_shift_id`) REFERENCES `staff_shifts` (`id`),
  CONSTRAINT `fk_reservations_table` FOREIGN KEY (`table_id`) REFERENCES `restaurant_tables` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `restaurant_sections` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `kind` varchar(8) NOT NULL,
  `name` varchar(80) NOT NULL,
  `active` tinyint(1) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_restaurant_section_kind_name` (`kind`,`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `restaurant_settings` (
  `id` int NOT NULL,
  `address` varchar(300) NOT NULL,
  `phone` varchar(30) NOT NULL,
  `email` varchar(254) NOT NULL,
  `about_text` varchar(2000) NOT NULL,
  `about_image_url` varchar(500) NOT NULL,
  `opening_time` time NOT NULL,
  `closing_time` time NOT NULL,
  `duration_minutes` int NOT NULL,
  `slot_minutes` int NOT NULL,
  `change_notice_minutes` int NOT NULL,
  `check_in_minutes` int NOT NULL,
  `no_show_minutes` int NOT NULL,
  `version` bigint NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `restaurant_tables` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `code` varchar(32) NOT NULL,
  `table_type` varchar(40) NOT NULL,
  `capacity` int NOT NULL,
  `active` tinyint(1) NOT NULL DEFAULT '1',
  `table_kind` varchar(40) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `sepay_transfers` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `payment_intent_id` bigint NOT NULL,
  `provider_transaction_id` varchar(80) NOT NULL,
  `provider_reference` varchar(100) DEFAULT NULL,
  `amount` decimal(16,0) DEFAULT NULL,
  `transaction_at` datetime(6) DEFAULT NULL,
  `review_reason` varchar(120) DEFAULT NULL,
  `resolved_at` datetime(6) DEFAULT NULL,
  `resolved_by` varchar(80) DEFAULT NULL,
  `resolution_note` varchar(300) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sepay_transfer_provider_tx` (`provider_transaction_id`),
  KEY `ix_sepay_transfer_intent` (`payment_intent_id`,`id`),
  CONSTRAINT `fk_sepay_transfer_intent` FOREIGN KEY (`payment_intent_id`) REFERENCES `payment_intents` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `sms_otp_limits` (
  `rate_key` varchar(100) NOT NULL,
  `hits` int NOT NULL,
  `expires_at` datetime(6) NOT NULL,
  `last_hit_at` datetime(6) NOT NULL,
  PRIMARY KEY (`rate_key`),
  KEY `ix_sms_otp_limits_expiry` (`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `staff_shifts` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `opened_at` datetime NOT NULL,
  `closed_at` datetime DEFAULT NULL,
  `opening_cash` decimal(14,0) NOT NULL DEFAULT '0',
  `cash_sales` decimal(18,0) DEFAULT NULL,
  `other_sales` decimal(18,0) DEFAULT NULL,
  `counted_cash` decimal(18,0) DEFAULT NULL,
  `cash_difference` decimal(18,0) DEFAULT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'OPEN',
  PRIMARY KEY (`id`),
  KEY `idx_staff_shifts_employee_status` (`employee_id`,`status`),
  KEY `idx_staff_shifts_opened` (`opened_at`),
  CONSTRAINT `fk_staff_shifts_employee` FOREIGN KEY (`employee_id`) REFERENCES `app_users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `tracking_events` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `session_id` varchar(36) NOT NULL,
  `event_key` varchar(100) NOT NULL,
  `event_type` varchar(25) NOT NULL,
  `occurred_at` datetime(6) NOT NULL,
  `actor_kind` varchar(8) NOT NULL,
  `page_key` varchar(30) NOT NULL,
  `dish_id` bigint DEFAULT NULL,
  `term` varchar(90) DEFAULT NULL,
  `quantity` int DEFAULT NULL,
  `active_seconds` int DEFAULT NULL,
  `flow_key` varchar(36) DEFAULT NULL,
  `reservation_id` bigint DEFAULT NULL,
  `requires_deposit` tinyint(1) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tracking_event_key` (`event_key`),
  KEY `fk_tracking_event_session` (`session_id`),
  KEY `ix_tracking_time_actor` (`occurred_at`,`actor_kind`,`event_type`),
  KEY `ix_tracking_type_time` (`event_type`,`occurred_at`),
  KEY `ix_tracking_flow` (`flow_key`,`event_type`),
  KEY `ix_tracking_reservation` (`reservation_id`,`event_type`),
  CONSTRAINT `fk_tracking_event_session` FOREIGN KEY (`session_id`) REFERENCES `tracking_sessions` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `tracking_sessions` (
  `id` varchar(36) NOT NULL,
  `browser_id` varchar(36) NOT NULL,
  `user_id` bigint DEFAULT NULL,
  `device_type` varchar(12) DEFAULT NULL,
  `started_at` datetime(6) NOT NULL,
  `last_activity_at` datetime(6) NOT NULL,
  `ended_at` datetime(6) DEFAULT NULL,
  `consent_revoked_at` datetime(6) DEFAULT NULL,
  `request_window` datetime(6) DEFAULT NULL,
  `request_count` int NOT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_tracking_browser_activity` (`browser_id`,`last_activity_at`),
  KEY `ix_tracking_session_expiry` (`last_activity_at`),
  KEY `ix_tracking_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `voucher_usages` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `voucher_id` bigint NOT NULL,
  `order_id` bigint NOT NULL,
  `active_order_id` bigint DEFAULT NULL,
  `customer_key` varchar(80) DEFAULT NULL,
  `code` varchar(32) NOT NULL,
  `discount_type` varchar(10) NOT NULL,
  `discount_value` decimal(18,2) NOT NULL,
  `minimum_total` decimal(16,0) NOT NULL,
  `maximum_discount` decimal(16,0) DEFAULT NULL,
  `discount_amount` decimal(16,0) NOT NULL,
  `status` varchar(10) NOT NULL,
  `held_at` datetime(6) NOT NULL,
  `closed_at` datetime(6) DEFAULT NULL,
  `demo` tinyint(1) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voucher_usage_active_order` (`active_order_id`),
  KEY `ix_voucher_usage_limits` (`voucher_id`,`status`,`demo`,`customer_key`),
  KEY `ix_voucher_usage_order` (`order_id`),
  CONSTRAINT `fk_voucher_usage_order` FOREIGN KEY (`order_id`) REFERENCES `dining_orders` (`id`),
  CONSTRAINT `fk_voucher_usage_voucher` FOREIGN KEY (`voucher_id`) REFERENCES `vouchers` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `vouchers` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `code` varchar(32) NOT NULL,
  `title` varchar(120) NOT NULL,
  `discount_type` varchar(10) NOT NULL,
  `discount_value` decimal(18,2) NOT NULL,
  `minimum_total` decimal(16,0) NOT NULL,
  `maximum_discount` decimal(16,0) DEFAULT NULL,
  `starts_at` datetime(6) NOT NULL,
  `ends_at` datetime(6) NOT NULL,
  `total_limit` int DEFAULT NULL,
  `customer_limit` int DEFAULT NULL,
  `public_offer` tinyint(1) NOT NULL,
  `enabled` tinyint(1) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_voucher_code` (`code`),
  KEY `ix_voucher_public` (`public_offer`,`enabled`,`ends_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

SET FOREIGN_KEY_CHECKS = 1;

-- Bảo vệ lịch sử thao tác.
CREATE TRIGGER IF NOT EXISTS employee_activity_no_update BEFORE UPDATE ON employee_activity
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Audit history is append-only';
CREATE TRIGGER IF NOT EXISTS employee_activity_no_delete BEFORE DELETE ON employee_activity
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Audit history is append-only';
CREATE TRIGGER IF NOT EXISTS admin_activity_no_update BEFORE UPDATE ON admin_activity
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Legacy audit history is read-only';
CREATE TRIGGER IF NOT EXISTS admin_activity_no_delete BEFORE DELETE ON admin_activity
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Legacy audit history is read-only';
