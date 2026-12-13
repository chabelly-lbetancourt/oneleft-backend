-- frontend#55 · Android devices that get the notices through Firebase Cloud Messaging, even with the app closed.
-- A token belongs to one person: if someone else signs in on the same phone, it moves to them. A new table, so the
-- previous version of the service keeps working with this schema
CREATE TABLE device_token
(
    token         varchar(1024) PRIMARY KEY,
    user_id       uuid                     NOT NULL,
    language      varchar(2)               NOT NULL,
    -- Refreshed every time the app registers it again: the oldest devices are forgotten beyond the limit per person
    registered_at timestamp with time zone NOT NULL
);

CREATE INDEX device_token_user ON device_token (user_id);
