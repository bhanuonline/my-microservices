-- services/partner-api: two partner systems using client_credentials.
-- Mirrors the in-memory beans in SecurityConfig (inmemory profile).
--
--   client_id        secret          scopes
--   partner-acme     acme-secret     products.read, products.write, orders.read, orders.write, reports.read, webhooks.manage
--   partner-globex   globex-secret   products.read, orders.read  (read-only: shows scope enforcement)
--
-- Access tokens for these clients get aud=["partner-api"] and a client_id claim
-- (see PartnerApiTokens); partner-api rejects tokens without them.

INSERT INTO oauth2_registered_client (
    id, client_id, client_id_issued_at, client_secret, client_secret_expires_at,
    client_name, client_authentication_methods, authorization_grant_types,
    redirect_uris, post_logout_redirect_uris, scopes,
    client_settings, token_settings
) VALUES (
    'partner-acme-uuid-00000000000000005',
    'partner-acme',
    CURRENT_TIMESTAMP,
    '{bcrypt}$2a$10$HoqqZ0O2mTSdYFfYbejXE.ENDis1KXl9Uk.VY8D9t.q8YdX54y1d.',
    NULL,
    'Partner ACME',
    'client_secret_basic',
    'client_credentials',
    NULL,
    NULL,
    'products.read,products.write,orders.read,orders.write,reports.read,webhooks.manage',
    '{"@class":"java.util.Collections$UnmodifiableMap","settings.client.require-proof-key":false,"settings.client.require-authorization-consent":false}',
    '{"@class":"java.util.Collections$UnmodifiableMap","settings.token.reuse-refresh-tokens":true,"settings.token.id-token-signature-algorithm":["org.springframework.security.oauth2.jose.jws.SignatureAlgorithm","RS256"],"settings.token.access-token-time-to-live":["java.time.Duration",300.000000000],"settings.token.access-token-format":{"@class":"org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat","value":"self-contained"},"settings.token.refresh-token-time-to-live":["java.time.Duration",3600.000000000],"settings.token.authorization-code-time-to-live":["java.time.Duration",300.000000000],"settings.token.device-code-time-to-live":["java.time.Duration",300.000000000]}'
), (
    'partner-globex-uuid-0000000000000006',
    'partner-globex',
    CURRENT_TIMESTAMP,
    '{bcrypt}$2a$10$A57HwqkgVawEFXkmPCrliei2pApp73.7c8cosuNt1u7gmdUeviPVG',
    NULL,
    'Partner Globex',
    'client_secret_basic',
    'client_credentials',
    NULL,
    NULL,
    'products.read,orders.read',
    '{"@class":"java.util.Collections$UnmodifiableMap","settings.client.require-proof-key":false,"settings.client.require-authorization-consent":false}',
    '{"@class":"java.util.Collections$UnmodifiableMap","settings.token.reuse-refresh-tokens":true,"settings.token.id-token-signature-algorithm":["org.springframework.security.oauth2.jose.jws.SignatureAlgorithm","RS256"],"settings.token.access-token-time-to-live":["java.time.Duration",300.000000000],"settings.token.access-token-format":{"@class":"org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat","value":"self-contained"},"settings.token.refresh-token-time-to-live":["java.time.Duration",3600.000000000],"settings.token.authorization-code-time-to-live":["java.time.Duration",300.000000000],"settings.token.device-code-time-to-live":["java.time.Duration",300.000000000]}'
);
