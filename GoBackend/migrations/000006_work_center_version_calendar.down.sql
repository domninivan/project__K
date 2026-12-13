-- Откат 000006: восстановить work_center_schedule из начальной версии
-- календаря (1970-01-01) и убрать новые объекты.

CREATE TABLE work_center_schedule (
    work_center_id INTEGER NOT NULL,
    day_of_week    SMALLINT NOT NULL,
    start_time     TIME WITHOUT TIME ZONE NOT NULL,
    end_time       TIME WITHOUT TIME ZONE NOT NULL,

    CONSTRAINT pk_work_center_schedule
        PRIMARY KEY (work_center_id, day_of_week),

    CONSTRAINT fk_work_center_schedule_work_center
        FOREIGN KEY (work_center_id)
        REFERENCES work_center(id)
        ON DELETE CASCADE,

    CONSTRAINT chk_work_center_schedule_day_of_week
        CHECK (day_of_week BETWEEN 1 AND 7), -- ISO: Пн=1 .. Вс=7

    CONSTRAINT chk_work_center_schedule_time_range
        CHECK (start_time < end_time)
);

INSERT INTO work_center_schedule (work_center_id, day_of_week, start_time, end_time)
SELECT cv.work_center_id, d.day_of_week, d.start_time, d.end_time
  FROM work_center_calendar_version cv
  JOIN work_center_calendar_day d ON d.calendar_version_id = cv.id
 WHERE cv.effective_from = DATE '1970-01-01';

ALTER TABLE scheduled_operation
    DROP CONSTRAINT fk_scheduled_operation_work_center,
    ADD  CONSTRAINT fk_scheduled_operation_work_center
         FOREIGN KEY (work_center_id) REFERENCES work_center(id) ON DELETE CASCADE;

DROP TABLE planning_state;
DROP TABLE work_center_calendar_day;
DROP TABLE work_center_calendar_version;

ALTER TABLE work_center
    DROP CONSTRAINT chk_work_center_version,
    DROP COLUMN archived_at,
    DROP COLUMN version;
