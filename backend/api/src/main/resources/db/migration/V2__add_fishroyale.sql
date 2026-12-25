-- Register Phase 1 priority launch game: Fish Royale (피시로얄)
INSERT INTO apps (app_id, package_name, signing_cert_sha256, category, is_kids_app, min_version_code, latest_version_code, store_url, config_json)
VALUES (
    'fishroyale',
    'com.msl.studio.fishroyale',
    'REPLACE_WITH_PLAY_SIGNING_SHA256',
    'GAME',
    FALSE,
    1,
    49,
    'https://play.google.com/store/apps/details?id=com.msl.studio.fishroyale',
    '{"kidsModeLocked": false, "adEnabled": true, "rewardedAdEnabled": true, "dailyAiQuota": 30, "rankingEnabled": true, "versionName": "1.3.36"}'::jsonb
)
ON CONFLICT (app_id) DO NOTHING;
