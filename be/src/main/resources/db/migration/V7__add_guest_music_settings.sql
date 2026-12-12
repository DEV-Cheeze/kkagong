ALTER TABLE guest_setting
    ADD COLUMN music_volume INTEGER NOT NULL DEFAULT 50
        CHECK (music_volume BETWEEN 0 AND 100);

ALTER TABLE guest_setting
    ADD COLUMN music_shuffle_enabled BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE guest_setting
    ADD COLUMN music_spatial_audio_enabled BOOLEAN NOT NULL DEFAULT FALSE;
