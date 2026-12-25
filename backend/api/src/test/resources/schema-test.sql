CREATE TABLE IF NOT EXISTS apps (
    app_id                  VARCHAR(64) PRIMARY KEY,
    package_name            VARCHAR(160) NOT NULL UNIQUE,
    signing_cert_sha256     VARCHAR(128) NOT NULL,
    category                VARCHAR(16)  NOT NULL,
    is_kids_app             BOOLEAN      NOT NULL DEFAULT FALSE,
    min_version_code        INTEGER      NOT NULL DEFAULT 1,
    latest_version_code     INTEGER      NOT NULL DEFAULT 1,
    maintenance_mode        BOOLEAN      NOT NULL DEFAULT FALSE,
    maintenance_message     CLOB,
    store_url               CLOB,
    config_json             CLOB         NOT NULL DEFAULT '{}',
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS users (
    user_id                 UUID PRIMARY KEY,
    app_id                  VARCHAR(64)  NOT NULL REFERENCES apps(app_id),
    auth_provider           VARCHAR(32)  NOT NULL,
    provider_sub            VARCHAR(255) NOT NULL,
    status                  VARCHAR(24)  NOT NULL DEFAULT 'ACTIVE',
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted_at              TIMESTAMP WITH TIME ZONE,
    UNIQUE (app_id, auth_provider, provider_sub)
);

CREATE TABLE IF NOT EXISTS devices (
    device_id               UUID PRIMARY KEY,
    app_id                  VARCHAR(64)  NOT NULL REFERENCES apps(app_id),
    device_hash             VARCHAR(128) NOT NULL,
    user_id                 UUID         REFERENCES users(user_id),
    last_integrity_verdict  VARCHAR(64),
    verified_at             TIMESTAMP WITH TIME ZONE,
    is_blocked              BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (app_id, device_hash)
);

CREATE TABLE IF NOT EXISTS integrity_nonces (
    nonce                   VARCHAR(128) PRIMARY KEY,
    app_id                  VARCHAR(64)  NOT NULL REFERENCES apps(app_id),
    device_hash             VARCHAR(128) NOT NULL,
    expires_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at                 TIMESTAMP WITH TIME ZONE,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS entitlements (
    entitlement_id          UUID PRIMARY KEY,
    app_id                  VARCHAR(64)  NOT NULL REFERENCES apps(app_id),
    user_id                 UUID         REFERENCES users(user_id),
    device_hash             VARCHAR(128),
    product_id              VARCHAR(128) NOT NULL,
    purchase_token_hash     VARCHAR(128) NOT NULL UNIQUE,
    status                  VARCHAR(32)  NOT NULL,
    expires_at              TIMESTAMP WITH TIME ZONE,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS billing_webhook_events (
    event_id                UUID PRIMARY KEY,
    message_id              VARCHAR(128) NOT NULL UNIQUE,
    package_name            VARCHAR(160),
    notification_type       VARCHAR(64),
    purchase_token_hash     VARCHAR(128),
    raw_payload             CLOB         NOT NULL,
    processed_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS usage_quotas (
    app_id                  VARCHAR(64)  NOT NULL REFERENCES apps(app_id),
    subject_id              VARCHAR(128) NOT NULL,
    period_date             DATE         NOT NULL,
    request_count           INTEGER      NOT NULL DEFAULT 0,
    tokens_used             BIGINT       NOT NULL DEFAULT 0,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (app_id, subject_id, period_date)
);

CREATE TABLE IF NOT EXISTS inquiries (
    inquiry_id              UUID PRIMARY KEY,
    app_id                  VARCHAR(64),
    email                   VARCHAR(255) NOT NULL,
    inquiry_type            VARCHAR(32)  NOT NULL DEFAULT 'GENERAL_INQUIRY',
    message                 CLOB         NOT NULL,
    status                  VARCHAR(24)  NOT NULL DEFAULT 'OPEN',
    admin_note              CLOB,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS deletion_requests (
    request_id              UUID PRIMARY KEY,
    app_id                  VARCHAR(64)  NOT NULL,
    email                   VARCHAR(255) NOT NULL,
    user_identifier         VARCHAR(160),
    reason                  CLOB,
    status                  VARCHAR(24)  NOT NULL DEFAULT 'PENDING',
    admin_note              CLOB,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at            TIMESTAMP WITH TIME ZONE
);

MERGE INTO apps (app_id, package_name, signing_cert_sha256, category, is_kids_app, min_version_code, latest_version_code, store_url, config_json)
KEY (app_id)
VALUES
  ('quizmath', 'com.quizmath.app', 'REPLACE_WITH_PLAY_SIGNING_SHA256', 'KIDS', TRUE, 2, 3, 'https://play.google.com/store/apps/details?id=com.quizmath.app', '{"kidsModeLocked":true,"adEnabled":true,"adRating":"G","dailyAiQuota":2}'),
  ('quizword', 'com.quizword.app', 'REPLACE_WITH_PLAY_SIGNING_SHA256', 'KIDS', TRUE, 1, 5, 'https://play.google.com/store/apps/details?id=com.quizword.app', '{"kidsModeLocked":true,"adEnabled":true,"adRating":"G","dailyAiQuota":20}'),
  ('logikids', 'com.redev.logickids', 'REPLACE_WITH_PLAY_SIGNING_SHA256', 'KIDS', TRUE, 1, 17, 'https://play.google.com/store/apps/details?id=com.redev.logickids', '{"kidsModeLocked":true,"adEnabled":true,"adRating":"G","dailyAiQuota":30}'),
  ('defence', 'com.redev.ildangbaek', 'REPLACE_WITH_PLAY_SIGNING_SHA256', 'GAME', FALSE, 1, 23, 'https://play.google.com/store/apps/details?id=com.redev.ildangbaek', '{"kidsModeLocked":false,"adEnabled":true,"rewardedAdEnabled":true,"dailyAiQuota":30}'),
  ('fishroyale', 'com.msl.studio.fishroyale', 'REPLACE_WITH_PLAY_SIGNING_SHA256', 'GAME', FALSE, 1, 49, 'https://play.google.com/store/apps/details?id=com.msl.studio.fishroyale', '{"kidsModeLocked":false,"adEnabled":true,"rewardedAdEnabled":true,"dailyAiQuota":30}');
