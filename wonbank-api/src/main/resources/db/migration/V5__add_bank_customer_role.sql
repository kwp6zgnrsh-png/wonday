ALTER TABLE bank_customer
    ADD COLUMN customer_role VARCHAR(16)
        CHARACTER SET ascii COLLATE ascii_bin
        NOT NULL DEFAULT 'CUSTOMER',
    ADD CONSTRAINT ck_bank_customer_role CHECK (
        customer_role IN ('CUSTOMER', 'ADMIN')
    );