-- OAuth authorization server for MCP clients.
-- The first two tables follow the schema of Spring Authorization Server, adapted to PostgreSQL.

CREATE TABLE oauth2_registered_client (
    id                              VARCHAR(100) PRIMARY KEY,
    client_id                       VARCHAR(500) NOT NULL UNIQUE,
    client_id_issued_at             TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    client_secret                   VARCHAR(200),
    client_secret_expires_at        TIMESTAMPTZ,
    client_name                     VARCHAR(200) NOT NULL,
    client_authentication_methods   VARCHAR(1000) NOT NULL,
    authorization_grant_types       VARCHAR(1000) NOT NULL,
    redirect_uris                   TEXT,
    post_logout_redirect_uris       VARCHAR(1000),
    scopes                          VARCHAR(1000) NOT NULL,
    client_settings                 VARCHAR(2000) NOT NULL,
    token_settings                  VARCHAR(2000) NOT NULL,
    -- When the metadata document was last read. Null for clients that registered themselves
    metadata_fetched_at             TIMESTAMPTZ
);

-- Tokens are stored as SHA-256 hashes
CREATE TABLE oauth2_authorization (
    id                              VARCHAR(100) PRIMARY KEY,
    registered_client_id            VARCHAR(100) NOT NULL REFERENCES oauth2_registered_client(id) ON DELETE CASCADE,
    principal_name                  VARCHAR(255) NOT NULL REFERENCES users(username) ON DELETE CASCADE ON UPDATE CASCADE,
    authorization_grant_type        VARCHAR(100) NOT NULL,
    authorized_scopes               VARCHAR(1000),
    attributes                      TEXT,
    state                           VARCHAR(500),
    authorization_code_value        TEXT,
    authorization_code_issued_at    TIMESTAMPTZ,
    authorization_code_expires_at   TIMESTAMPTZ,
    authorization_code_metadata     TEXT,
    access_token_value              TEXT,
    access_token_issued_at          TIMESTAMPTZ,
    access_token_expires_at         TIMESTAMPTZ,
    access_token_metadata           TEXT,
    access_token_type               VARCHAR(100),
    access_token_scopes             VARCHAR(1000),
    oidc_id_token_value             TEXT,
    oidc_id_token_issued_at         TIMESTAMPTZ,
    oidc_id_token_expires_at        TIMESTAMPTZ,
    oidc_id_token_metadata          TEXT,
    refresh_token_value             TEXT,
    refresh_token_issued_at         TIMESTAMPTZ,
    refresh_token_expires_at        TIMESTAMPTZ,
    refresh_token_metadata          TEXT,
    user_code_value                 TEXT,
    user_code_issued_at             TIMESTAMPTZ,
    user_code_expires_at            TIMESTAMPTZ,
    user_code_metadata              TEXT,
    device_code_value               TEXT,
    device_code_issued_at           TIMESTAMPTZ,
    device_code_expires_at          TIMESTAMPTZ,
    device_code_metadata            TEXT,
    created_at                      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_oauth2_authorization_client ON oauth2_authorization(registered_client_id);
CREATE INDEX idx_oauth2_authorization_principal ON oauth2_authorization(principal_name);
CREATE INDEX idx_oauth2_authorization_state ON oauth2_authorization(state);
CREATE INDEX idx_oauth2_authorization_code ON oauth2_authorization(authorization_code_value);
CREATE INDEX idx_oauth2_authorization_access_token ON oauth2_authorization(access_token_value);
CREATE INDEX idx_oauth2_authorization_refresh_token ON oauth2_authorization(refresh_token_value);

-- Refresh tokens that were replaced by a newer one, to detect stolen tokens
CREATE TABLE oauth2_replaced_refresh_token (
    token_hash                      VARCHAR(100) PRIMARY KEY,
    authorization_id                VARCHAR(100) NOT NULL REFERENCES oauth2_authorization(id) ON DELETE CASCADE,
    -- When an app exchanged it. Null when another token was exchanged instead, in the grace period
    used_at                         TIMESTAMPTZ
);

CREATE INDEX idx_oauth2_replaced_refresh_token_authorization ON oauth2_replaced_refresh_token(authorization_id);
