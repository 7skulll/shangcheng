ALTER TABLE mall_user
    ADD COLUMN password_hash VARCHAR(255) NULL AFTER status,
    ADD COLUMN nickname VARCHAR(64) NULL AFTER password_hash;
