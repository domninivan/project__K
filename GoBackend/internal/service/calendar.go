package service

import (
	"time"

	"github.com/domninivan/project__K/GoBackend/internal/model"
)

// ExpandCalendar — чистая функция расчёта: раскрывает версии недельного
// календаря в рабочие интервалы на каждую дату [from..to] включительно
// (границы — локальные полуночи в tz). Для даты D действует последняя версия
// с effective_from <= D (versions отсортированы по effective_from по
// возрастанию, как возвращает repository.Calendar.GetCalendarVersions);
// будущая версия не меняет доступность до своей даты. Версия без day-строк
// — полностью нерабочая неделя. Результат отсортирован и слит
// (mergeWindows из planner.go, тот же пакет).
//
// Используется availability (#59), расчётом покрытия при изменении
// календаря (#59/#61) и позже агрегатами загрузки (#63).
func ExpandCalendar(versions []model.CalendarVersion, from, to time.Time, tz *time.Location) []timeWindow {
	if len(versions) == 0 || tz == nil {
		return nil
	}
	out := make([]timeWindow, 0, 8)
	for day := dateIn(from, tz); !day.After(dateIn(to, tz)); day = day.AddDate(0, 0, 1) {
		v := activeVersion(versions, day)
		if v == nil {
			continue
		}
		dow := ((int(day.Weekday()) + 6) % 7) + 1 // Пн=1 .. Вс=7
		for _, d := range v.Days {
			if d.DayOfWeek != dow {
				continue
			}
			start := time.Date(day.Year(), day.Month(), day.Day(), d.StartTime.Minutes()/60, d.StartTime.Minutes()%60, 0, 0, tz)
			end := time.Date(day.Year(), day.Month(), day.Day(), d.EndTime.Minutes()/60, d.EndTime.Minutes()%60, 0, 0, tz)
			if end.After(start) {
				out = append(out, timeWindow{start: start, end: end})
			}
		}
	}
	return mergeWindows(out)
}

// activeVersion — последняя версия с effective_from <= day
// (versions отсортированы по effective_from). Date хранит полночь UTC,
// day — полночь tz, поэтому сравниваем календарные даты, а не моменты.
func activeVersion(versions []model.CalendarVersion, day time.Time) *model.CalendarVersion {
	var found *model.CalendarVersion
	for i := range versions {
		raw := versions[i].EffectiveFrom.Time()
		eff := time.Date(raw.Year(), raw.Month(), raw.Day(), 0, 0, 0, 0, day.Location())
		if !eff.After(day) {
			found = &versions[i]
		} else {
			break
		}
	}
	return found
}

func tzOf(t time.Time) *time.Location { return t.Location() }
