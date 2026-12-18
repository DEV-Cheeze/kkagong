-- Preserve the privacy of existing task lists until the guest chooses to share them.
ALTER TABLE guest_setting ADD COLUMN share_today_tasks BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE guest_setting ALTER COLUMN share_today_tasks SET DEFAULT TRUE;
