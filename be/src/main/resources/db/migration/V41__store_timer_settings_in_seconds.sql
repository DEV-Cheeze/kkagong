-- 기존 WAS와 새 WAS가 전환 중에도 같은 설정 행을 읽을 수 있도록 초 컬럼을 추가한다.
ALTER TABLE guest_setting
    ADD COLUMN focus_seconds INTEGER,
    ADD COLUMN short_break_seconds INTEGER,
    ADD COLUMN long_break_seconds INTEGER;

UPDATE guest_setting
SET focus_seconds = focus_minutes * 60,
    short_break_seconds = short_break_minutes * 60,
    long_break_seconds = long_break_minutes * 60;

ALTER TABLE guest_setting
    ALTER COLUMN focus_seconds SET NOT NULL,
    ALTER COLUMN short_break_seconds SET NOT NULL,
    ALTER COLUMN long_break_seconds SET NOT NULL;

CREATE FUNCTION sync_guest_timer_duration_units() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        NEW.focus_seconds := COALESCE(NEW.focus_seconds, NEW.focus_minutes * 60);
        NEW.short_break_seconds := COALESCE(NEW.short_break_seconds, NEW.short_break_minutes * 60);
        NEW.long_break_seconds := COALESCE(NEW.long_break_seconds, NEW.long_break_minutes * 60);
    ELSE
        -- 구버전이 실제로 변경한 분 값만 반영해, 다른 설정 변경으로 초 정밀도를 잃지 않게 한다.
        IF NEW.focus_seconds = OLD.focus_seconds AND NEW.focus_minutes <> OLD.focus_minutes THEN
            NEW.focus_seconds := NEW.focus_minutes * 60;
        END IF;
        IF NEW.short_break_seconds = OLD.short_break_seconds AND NEW.short_break_minutes <> OLD.short_break_minutes THEN
            NEW.short_break_seconds := NEW.short_break_minutes * 60;
        END IF;
        IF NEW.long_break_seconds = OLD.long_break_seconds AND NEW.long_break_minutes <> OLD.long_break_minutes THEN
            NEW.long_break_seconds := NEW.long_break_minutes * 60;
        END IF;
    END IF;

    -- 구버전은 분 정밀도로 읽는다. 새 WAS의 기준은 항상 초 컬럼이다.
    NEW.focus_minutes := NEW.focus_seconds / 60;
    NEW.short_break_minutes := NEW.short_break_seconds / 60;
    NEW.long_break_minutes := NEW.long_break_seconds / 60;
    RETURN NEW;
END;
$$;

CREATE TRIGGER guest_setting_sync_timer_units
BEFORE INSERT OR UPDATE OF focus_seconds, short_break_seconds, long_break_seconds,
    focus_minutes, short_break_minutes, long_break_minutes ON guest_setting
FOR EACH ROW EXECUTE FUNCTION sync_guest_timer_duration_units();
