-- "Avísame" is confirmed by a link before the address joins the provider's list: the worker mints the token when it
-- sends the email and only its SHA-256 hash is kept, with an expiry, like a contact's verification. A lead is
-- confirmed when confirmed_at is set; the calculator and partner leads are confirmed when they are created, and the
-- ones that existed before this migration were already subscribed, so they count as confirmed at creation.
ALTER TABLE leads
    ADD COLUMN confirmed_at        TIMESTAMPTZ,
    ADD COLUMN confirm_token_hash  TEXT UNIQUE,
    ADD COLUMN confirm_expires_at  TIMESTAMPTZ;

UPDATE leads SET confirmed_at = created_at WHERE confirmed_at IS NULL;
