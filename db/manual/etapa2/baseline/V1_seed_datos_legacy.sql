-- Datos de ejemplo "legados" (anteriores a la etapa 2) para comprobar que los
-- scripts V2 se aplican tambien sobre una base con datos. Solo para la base
-- descartable de verificacion; no se ejecuta en ninguna base real.
-- Los ids son fijos para que los casos sean reproducibles.

INSERT INTO users (id, external_id, active, created_at, email, last_name, name, password)
VALUES (1, UNHEX(REPLACE(UUID(),'-','')), b'1', NOW(6), 'legacy@test.com', 'Legacy', 'Cliente', 'x');

INSERT INTO addresses (id, external_id, active, user_id, city, street, street_number, zip_code)
VALUES (1, UNHEX(REPLACE(UUID(),'-','')), b'1', 1, 'Rosario', 'Calle', '123', '2000');

INSERT INTO suppliers (id, external_id, active, name, contact) VALUES (1, UNHEX(REPLACE(UUID(),'-','')), b'1', 'Prov', 'c');
INSERT INTO brands (id, external_id, active, name) VALUES (1, UNHEX(REPLACE(UUID(),'-','')), b'1', 'Marca');
INSERT INTO categories (id, external_id, active, name) VALUES (1, UNHEX(REPLACE(UUID(),'-','')), b'1', 'Cat');
INSERT INTO products (id, external_id, active, brand_id, category_id, supplier_id, name)
VALUES (1, UNHEX(REPLACE(UUID(),'-','')), b'1', 1, 1, 1, 'Malbec');
INSERT INTO product_variants (id, external_id, active, price, stock, product_id, attribute)
VALUES (1, UNHEX(REPLACE(UUID(),'-','')), b'1', 1500.00, 40, 1, '750 ml'),
       (2, UNHEX(REPLACE(UUID(),'-','')), b'1', 2800.00, 12, 1, '1500 ml');

INSERT INTO orders (id, external_id, total, address_id, created_at, user_id, delivery_type, status) VALUES
 (1, UNHEX(REPLACE(UUID(),'-','')), 3000.00, 1,    NOW(6), 1, 'DELIVERY', 'PAID'),
 (2, UNHEX(REPLACE(UUID(),'-','')), 2800.00, NULL, NOW(6), 1, 'PICKUP',   'CANCELLED');

INSERT INTO order_items (id, external_id, quantity, subtotal, unit_price, order_id, product_variant_id) VALUES
 (1, UNHEX(REPLACE(UUID(),'-','')), 2, 3000.00, 1500.00, 1, 1),
 (2, UNHEX(REPLACE(UUID(),'-','')), 1, 2800.00, 2800.00, 2, 2);

INSERT INTO payments (id, external_id, amount, created_at, order_id, payment_method, status)
VALUES (1, UNHEX(REPLACE(UUID(),'-','')), 3000.00, NOW(6), 1, 'CASH', 'APPROVED');

INSERT INTO stock_movements (id, external_id, quantity, movement_date, variant_id, reason, stock_movement_type) VALUES
 (1, UNHEX(REPLACE(UUID(),'-','')), 50, NOW(6), 1, 'Ingreso inicial', 'ENTRY'),
 (2, UNHEX(REPLACE(UUID(),'-','')), -2, NOW(6), 1, 'Venta pedido 1', 'SALE'),
 (3, UNHEX(REPLACE(UUID(),'-','')), -1, NOW(6), 2, 'Venta pedido 2', 'SALE'),
 (4, UNHEX(REPLACE(UUID(),'-','')),  1, NOW(6), 2, 'Cancelacion pedido 2', 'CANCELLATION'),
 (5, UNHEX(REPLACE(UUID(),'-','')), -8, NOW(6), 1, 'Ajuste', 'ADJUSTMENT');
