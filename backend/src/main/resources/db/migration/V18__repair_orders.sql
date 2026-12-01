CREATE TABLE repair_orders (
  folio_number BIGINT PRIMARY KEY AUTO_INCREMENT,
  id BINARY(16) NOT NULL UNIQUE,
  workshop_id BINARY(16) NOT NULL,
  client_id BINARY(16) NOT NULL,
  vehicle_id BINARY(16) NOT NULL,
  client_name VARCHAR(150) NOT NULL,
  client_email VARCHAR(254) NOT NULL,
  workshop_name VARCHAR(150) NOT NULL,
  vin VARCHAR(17) NOT NULL,
  plate VARCHAR(10) NOT NULL,
  vehicle_label VARCHAR(230) NOT NULL,
  intake TEXT NOT NULL,
  mileage BIGINT NULL,
  received_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  received_by BINARY(16) NOT NULL,
  responsible_id BINARY(16) NULL,
  responsible_name VARCHAR(150) NULL,
  handed_at TIMESTAMP(6) NULL,
  handed_by BINARY(16) NULL,
  state VARCHAR(16) NOT NULL DEFAULT 'RECEPCION',
  revision BIGINT NOT NULL DEFAULT 0,
  INDEX idx_repair_orders_workshop (workshop_id, folio_number),
  INDEX idx_repair_orders_responsible (responsible_id, workshop_id, folio_number),
  FOREIGN KEY (workshop_id) REFERENCES workshops(id),
  FOREIGN KEY (client_id) REFERENCES clients(id),
  FOREIGN KEY (vehicle_id) REFERENCES vehicles(id),
  FOREIGN KEY (received_by) REFERENCES users(id),
  FOREIGN KEY (responsible_id) REFERENCES users(id),
  FOREIGN KEY (handed_by) REFERENCES users(id)
);

CREATE TABLE repair_order_photos (
  id BINARY(16) PRIMARY KEY,
  order_id BINARY(16) NOT NULL,
  content_type VARCHAR(24) NOT NULL,
  image_data MEDIUMBLOB NOT NULL,
  uploaded_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  INDEX idx_repair_photo_order (order_id, uploaded_at),
  FOREIGN KEY (order_id) REFERENCES repair_orders(id)
);

CREATE TABLE repair_order_quotes (
  order_id BINARY(16) PRIMARY KEY,
  service_type VARCHAR(100) NOT NULL,
  estimated_exit TIMESTAMP(6) NOT NULL,
  specifications TEXT NOT NULL,
  vehicle_condition TEXT NOT NULL,
  actions_performed TEXT NOT NULL,
  diagnosis TEXT NOT NULL,
  items JSON NOT NULL,
  total DECIMAL(15,2) NOT NULL,
  issued_by BINARY(16) NOT NULL,
  issued_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  FOREIGN KEY (order_id) REFERENCES repair_orders(id),
  FOREIGN KEY (issued_by) REFERENCES users(id)
);
