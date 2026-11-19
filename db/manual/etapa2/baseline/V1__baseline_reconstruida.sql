-- Linea base RECONSTRUIDA del esquema previo a los scripts V2 (solo estructura).
--
-- Se genero levantando, contra una base descartable, la aplicacion tal como era
-- en el commit 743b1da ("direcciones", 2026-11-10), anterior al primer commit que
-- agrego columnas de la etapa 2 a las entidades, y volcando el esquema con
-- mysqldump --no-data. Equivale al esquema que README.md describe como "linea
-- base observada" (sin columnas, indices ni CHECK de la etapa 2).
--
-- NO es un volcado de la base de desarrollo: sirve unicamente para verificar los
-- scripts V2 en una base descartable (ver scripts/verify-schema.ps1).
-- mysqldump ordena las tablas alfabeticamente: se desactivan las FK mientras se crean.
SET FOREIGN_KEY_CHECKS=0;

CREATE TABLE `addresses` (
  `active` bit(1) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `external_id` binary(16) NOT NULL,
  `apartment_number` varchar(255) DEFAULT NULL,
  `city` varchar(255) NOT NULL,
  `floor` varchar(255) DEFAULT NULL,
  `street` varchar(255) NOT NULL,
  `street_number` varchar(255) NOT NULL,
  `zip_code` varchar(255) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKsq4iq64fq7nh87bedjanlpflr` (`external_id`),
  KEY `FK1fa36y2oqhao3wgg2rw1pi459` (`user_id`),
  CONSTRAINT `FK1fa36y2oqhao3wgg2rw1pi459` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `brands` (
  `active` bit(1) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `external_id` binary(16) NOT NULL,
  `name` varchar(255) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK20tiog1qobfxyafbvckfjxv1s` (`external_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `cart_items` (
  `quantity` int NOT NULL,
  `cart_id` bigint NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `product_variant_id` bigint NOT NULL,
  `external_id` binary(16) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKgsd2omh6dn3xdhlr5ta36gu4o` (`cart_id`,`product_variant_id`),
  UNIQUE KEY `UKl8j05pomuoiebp7tcq5kdqwwk` (`external_id`),
  KEY `FKn1s4l7h0vm4o259wpu7ft0y2y` (`product_variant_id`),
  CONSTRAINT `FKn1s4l7h0vm4o259wpu7ft0y2y` FOREIGN KEY (`product_variant_id`) REFERENCES `product_variants` (`id`),
  CONSTRAINT `FKpcttvuq4mxppo8sxggjtn5i2c` FOREIGN KEY (`cart_id`) REFERENCES `carts` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `carts` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `last_updated` datetime(6) NOT NULL,
  `user_id` bigint NOT NULL,
  `external_id` binary(16) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK64t7ox312pqal3p7fg9o503c2` (`user_id`),
  UNIQUE KEY `UKg54cp3vysp91ne9anbon3rdc9` (`external_id`),
  CONSTRAINT `FKb5o626f86h46m4s7ms6ginnop` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `categories` (
  `active` bit(1) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `external_id` binary(16) NOT NULL,
  `name` varchar(255) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK623ggp9v2uc3ufapf9smclaqu` (`external_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `credentials_entity` (
  `enabled` tinyint(1) NOT NULL DEFAULT '1',
  `id` bigint NOT NULL AUTO_INCREMENT,
  `usuario_id` bigint DEFAULT NULL,
  `refresh_token` varchar(2048) DEFAULT NULL,
  `password` varchar(255) NOT NULL,
  `username` varchar(255) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKkmkdnbsbupcm375kaud4wrqdf` (`username`),
  UNIQUE KEY `UKk5y5ss3wh38kvoc8u2wq96jb8` (`usuario_id`),
  CONSTRAINT `FKe560gk37t3w97md8cpcp330po` FOREIGN KEY (`usuario_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `credentials_roles` (
  `credential_id` bigint NOT NULL,
  `role_id` bigint NOT NULL,
  PRIMARY KEY (`credential_id`,`role_id`),
  KEY `FKn5ogp7ge9di3vmlkhwaf1818x` (`role_id`),
  CONSTRAINT `FK4i67bfrub91k3rfphb3jfe538` FOREIGN KEY (`credential_id`) REFERENCES `credentials_entity` (`id`),
  CONSTRAINT `FKn5ogp7ge9di3vmlkhwaf1818x` FOREIGN KEY (`role_id`) REFERENCES `role_entity` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `notifications` (
  `is_read` bit(1) NOT NULL,
  `sent` bit(1) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `external_id` binary(16) NOT NULL,
  `message` varchar(255) NOT NULL,
  `type` enum('NEW_PROMOTION','ORDER_CANCELLED','ORDER_COMPLETED','ORDER_CONFIRMED','ORDER_CREATED','ORDER_PREPARING','PASSWORD_CHANGED','USER_REGISTRATION') NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKidsj7l9dakmbog7l95ldslcpn` (`external_id`),
  KEY `FK9y21adhxn0ayjhfocscqox7bh` (`user_id`),
  CONSTRAINT `FK9y21adhxn0ayjhfocscqox7bh` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `offer_products` (
  `discounted_price` decimal(19,2) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `offer_id` bigint NOT NULL,
  `product_variant_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FK3tkq27n3jyg8ttb6799mi908` (`offer_id`),
  KEY `FKdqu92ho18vcidy8elku5oi09t` (`product_variant_id`),
  CONSTRAINT `FK3tkq27n3jyg8ttb6799mi908` FOREIGN KEY (`offer_id`) REFERENCES `offers` (`id`),
  CONSTRAINT `FKdqu92ho18vcidy8elku5oi09t` FOREIGN KEY (`product_variant_id`) REFERENCES `product_variants` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `offers` (
  `active` bit(1) NOT NULL,
  `discount_percentage` decimal(19,2) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `end_date` datetime(6) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `start_date` datetime(6) NOT NULL,
  `external_id` binary(16) NOT NULL,
  `name` varchar(255) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK6eabhljdx4h62d375j6u7lr6d` (`external_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `order_items` (
  `quantity` int NOT NULL,
  `subtotal` decimal(19,2) NOT NULL,
  `unit_price` decimal(19,2) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `order_id` bigint NOT NULL,
  `product_variant_id` bigint NOT NULL,
  `external_id` binary(16) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKgoirgcitauf6hyclj8loua6by` (`external_id`),
  KEY `FKbioxgbv59vetrxe0ejfubep1w` (`order_id`),
  KEY `FKltmtlue0wixrg1cf0xo7x0l4d` (`product_variant_id`),
  CONSTRAINT `FKbioxgbv59vetrxe0ejfubep1w` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`),
  CONSTRAINT `FKltmtlue0wixrg1cf0xo7x0l4d` FOREIGN KEY (`product_variant_id`) REFERENCES `product_variants` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `orders` (
  `total` decimal(19,2) NOT NULL,
  `address_id` bigint DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `external_id` binary(16) NOT NULL,
  `delivery_type` enum('DELIVERY','PICKUP') NOT NULL,
  `status` enum('CANCELLED','PAID','PENDING_PAYMENT') DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKpu4vfqch7uput1taw9osno0u9` (`external_id`),
  KEY `FKhlglkvf5i60dv6dn397ethgpt` (`address_id`),
  KEY `FK32ql8ubntj5uh44ph9659tiih` (`user_id`),
  CONSTRAINT `FK32ql8ubntj5uh44ph9659tiih` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `FKhlglkvf5i60dv6dn397ethgpt` FOREIGN KEY (`address_id`) REFERENCES `addresses` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `payments` (
  `amount` decimal(19,2) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `order_id` bigint NOT NULL,
  `external_id` binary(16) NOT NULL,
  `payment_method` enum('CASH','CREDIT_CARD','DEBIT_CARD','MERCADO_PAGO','TRANSFER') NOT NULL,
  `status` enum('APPROVED','PENDING','REJECTED') NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK8vo36cen604as7etdfwmyjsxt` (`order_id`),
  UNIQUE KEY `UKbueivmvhh14ov2x0mtej2hfen` (`external_id`),
  CONSTRAINT `FK81gagumt0r8y3rmudcgpbk42l` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `permit_entity` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `permit` enum('ADDRESS_CREATE','ADDRESS_DELETE','ADDRESS_LIST','ADDRESS_LIST_BY_USER','ADDRESS_READ','ADDRESS_UPDATE','BRAND_ACTIVATE','BRAND_CREATE','BRAND_DELETE','BRAND_LIST','BRAND_LIST_INACTIVE','BRAND_READ','BRAND_UPDATE','CART_CHECKOUT','CART_CLEAR','CART_CREATE_OR_UPDATE','CART_READ','CART_UPDATE_ITEM_QUANTITY','CATEGORY_ACTIVATE','CATEGORY_CREATE','CATEGORY_DELETE','CATEGORY_LIST','CATEGORY_LIST_INACTIVE','CATEGORY_READ','CATEGORY_UPDATE','NOTIFICATION_CREATE','NOTIFICATION_DELETE','NOTIFICATION_MARK_ALL_AS_READ','NOTIFICATION_MARK_AS_READ','NOTIFICATION_READ','NOTIFICATION_READ_BY_USER','OFFER_ACTIVATE','OFFER_ADD_PRODUCT','OFFER_CREATE','OFFER_DEACTIVATE','OFFER_LIST','OFFER_LIST_INACTIVE','OFFER_READ','OFFER_REMOVE_PRODUCT','OFFER_UPDATE','ORDER_CANCEL_ANY','ORDER_CANCEL_OWN','ORDER_MANAGE_STATUS','ORDER_READ','ORDER_READ_ALL','ORDER_READ_BY_USER','PAYMENT_CREATE','PAYMENT_READ','PRODUCT_ACTIVATE','PRODUCT_CREATE','PRODUCT_DELETE','PRODUCT_LIST','PRODUCT_LIST_INACTIVE','PRODUCT_READ','PRODUCT_UPDATE','PRODUCT_VARIANT_ACTIVATE','PRODUCT_VARIANT_CREATE','PRODUCT_VARIANT_DELETE','PRODUCT_VARIANT_LIST','PRODUCT_VARIANT_LIST_INACTIVE','PRODUCT_VARIANT_READ','PRODUCT_VARIANT_UPDATE','STOCK_ADJUSTMENT','STOCK_ENTRY','STOCK_MOVEMENT_LIST_BY_VARIANT','STOCK_MOVEMENT_READ','STOCK_READ','SUPPLIER_ACTIVATE','SUPPLIER_CREATE','SUPPLIER_DELETE','SUPPLIER_LIST','SUPPLIER_LIST_INACTIVE','SUPPLIER_READ','SUPPLIER_UPDATE','USER_CREATE','USER_DELETE','USER_LIST','USER_READ','USER_UPDATE') NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKorxmyt96s8gpddhlo4a8tqm4l` (`permit`)
) ENGINE=InnoDB AUTO_INCREMENT=80 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `product_images` (
  `principal` bit(1) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `product_id` bigint NOT NULL,
  `external_id` binary(16) NOT NULL,
  `image_path` varchar(500) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK3cmrhjntgpm3imssvtrn54wkq` (`external_id`),
  KEY `FKqnq71xsohugpqwf3c9gxmsuy` (`product_id`),
  CONSTRAINT `FKqnq71xsohugpqwf3c9gxmsuy` FOREIGN KEY (`product_id`) REFERENCES `products` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `product_variants` (
  `active` bit(1) NOT NULL,
  `price` decimal(38,2) NOT NULL,
  `stock` int NOT NULL,
  `wholesale_min_qty` int DEFAULT NULL,
  `wholesale_price` decimal(38,2) DEFAULT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `product_id` bigint NOT NULL,
  `external_id` binary(16) NOT NULL,
  `attribute` varchar(255) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK1nwht8j97f59j8j60idjs66h8` (`external_id`),
  KEY `FKosqitn4s405cynmhb87lkvuau` (`product_id`),
  CONSTRAINT `FKosqitn4s405cynmhb87lkvuau` FOREIGN KEY (`product_id`) REFERENCES `products` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `products` (
  `active` bit(1) NOT NULL,
  `brand_id` bigint NOT NULL,
  `category_id` bigint NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `supplier_id` bigint NOT NULL,
  `external_id` binary(16) NOT NULL,
  `description` varchar(255) DEFAULT NULL,
  `name` varchar(255) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKg14e0ck7ng1yitxtkya2v9ded` (`external_id`),
  KEY `FKa3a4mpsfdf4d2y6r8ra3sc8mv` (`brand_id`),
  KEY `FKog2rp4qthbtt2lfyhfo32lsw9` (`category_id`),
  KEY `FK6i174ixi9087gcvvut45em7fd` (`supplier_id`),
  CONSTRAINT `FK6i174ixi9087gcvvut45em7fd` FOREIGN KEY (`supplier_id`) REFERENCES `suppliers` (`id`),
  CONSTRAINT `FKa3a4mpsfdf4d2y6r8ra3sc8mv` FOREIGN KEY (`brand_id`) REFERENCES `brands` (`id`),
  CONSTRAINT `FKog2rp4qthbtt2lfyhfo32lsw9` FOREIGN KEY (`category_id`) REFERENCES `categories` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `role_entity` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `role` enum('ROLE_ADMIN','ROLE_CUSTOMER','ROLE_EMPLOYEE','ROLE_GUEST') NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKfatso2c7tbx8ak975h7n59dtb` (`role`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `role_permits` (
  `permit_id` bigint NOT NULL,
  `role_id` bigint NOT NULL,
  PRIMARY KEY (`permit_id`,`role_id`),
  KEY `FKplm3q1nr83egju5jlffl8b6os` (`role_id`),
  CONSTRAINT `FKcey0gmsrlneqshtom8pupwbi8` FOREIGN KEY (`permit_id`) REFERENCES `permit_entity` (`id`),
  CONSTRAINT `FKplm3q1nr83egju5jlffl8b6os` FOREIGN KEY (`role_id`) REFERENCES `role_entity` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `stock_movements` (
  `quantity` int NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `movement_date` datetime(6) NOT NULL,
  `variant_id` bigint NOT NULL,
  `external_id` binary(16) NOT NULL,
  `reason` varchar(500) DEFAULT NULL,
  `stock_movement_type` enum('ADJUSTMENT','CANCELLATION','ENTRY','SALE') NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKhp91od4br2ux50rhp4p10dmrn` (`external_id`),
  KEY `FKo3rdw1xgft64g9fr8d3rnbt1q` (`variant_id`),
  CONSTRAINT `FKo3rdw1xgft64g9fr8d3rnbt1q` FOREIGN KEY (`variant_id`) REFERENCES `product_variants` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `suppliers` (
  `active` bit(1) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `external_id` binary(16) NOT NULL,
  `contact` varchar(255) DEFAULT NULL,
  `name` varchar(255) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKq805j0ofahoaptxppkdrlra97` (`external_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
CREATE TABLE `users` (
  `active` bit(1) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `id` bigint NOT NULL AUTO_INCREMENT,
  `external_id` binary(16) NOT NULL,
  `email` varchar(255) NOT NULL,
  `last_name` varchar(255) NOT NULL,
  `name` varchar(255) NOT NULL,
  `password` varchar(255) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKcup9hom3h5cte4btcq935d0uu` (`external_id`),
  UNIQUE KEY `UK6dotkott2kjsp8vw4d0m25fb7` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

SET FOREIGN_KEY_CHECKS=1;
