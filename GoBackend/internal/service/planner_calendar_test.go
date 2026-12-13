package service

import (
	"errors"
	"github.com/domninivan/project__K/GoBackend/internal/model"
	"testing"
	"time"
)

func calendarDate(s string) model.Date {
	t, _ := time.Parse("2006-01-02", s)
	return model.NewDateFromTime(t)
}
func calendarDays(start, end string) []model.ScheduleDay {
	a, _ := model.ParseClockTime(start)
	b, _ := model.ParseClockTime(end)
	var days []model.ScheduleDay
	for d := 1; d <= 7; d++ {
		days = append(days, model.ScheduleDay{DayOfWeek: d, StartTime: a, EndTime: b})
	}
	return days
}
func TestPlannerUsesFutureCalendarVersions(t *testing.T) {
	tz, _ := time.LoadLocation("Europe/Moscow")
	start := time.Date(2099, 1, 1, 9, 0, 0, 0, tz)
	for _, tc := range []struct {
		name     string
		versions []model.CalendarVersion
		quantity int
		finish   time.Time
		noWindow bool
	}{
		{"shorter shift", []model.CalendarVersion{
			{EffectiveFrom: calendarDate("2099-01-01"), Days: calendarDays("09:00", "11:00")},
			{EffectiveFrom: calendarDate("2099-01-02"), Days: calendarDays("12:00", "13:00")}}, 3, time.Date(2099, 1, 2, 13, 0, 0, 0, tz), false},
		{"opens later", []model.CalendarVersion{
			{EffectiveFrom: calendarDate("2099-01-01")},
			{EffectiveFrom: calendarDate("2099-01-03"), Days: calendarDays("10:00", "12:00")}}, 1, time.Date(2099, 1, 3, 11, 0, 0, 0, tz), false},
		{"permanent shutdown", []model.CalendarVersion{
			{EffectiveFrom: calendarDate("2099-01-01"), Days: calendarDays("09:00", "11:00")},
			{EffectiveFrom: calendarDate("2099-01-02")}}, 3, time.Time{}, true},
		{"reopens after shutdown", []model.CalendarVersion{
			{EffectiveFrom: calendarDate("2099-01-01"), Days: calendarDays("09:00", "11:00")},
			{EffectiveFrom: calendarDate("2099-01-02")},
			{EffectiveFrom: calendarDate("2099-01-04"), Days: calendarDays("14:00", "15:00")}}, 3, time.Date(2099, 1, 4, 15, 0, 0, 0, tz), false},
	} {
		t.Run(tc.name, func(t *testing.T) {
			req := model.PlanningRequest{OrderID: 1, EarliestStartAt: start, DueDate: calendarDate("2099-02-01"), Priority: model.PlanPriorityMedium,
				Items: []model.PlanningRequestItem{{OrderItemID: 1, ProductID: 1, Quantity: tc.quantity, Operations: []model.PlanningRequestOperation{{OperationID: 1, SequenceNumber: 1, OperationType: model.OpCutting, TimePerUnitSeconds: 3600}}}}}
			draft, err := BuildPlan(PlannerInput{Request: req, Timezone: tz, WorkCenters: []model.WorkCenter{{ID: 1, Active: true, OperationTypes: []string{"CUTTING"}}}, Calendars: map[int64][]model.CalendarVersion{1: tc.versions}})
			if tc.noWindow {
				if !errors.Is(err, model.ErrNoFreeWindow) {
					t.Fatalf("want no free window, got %v", err)
				}
				return
			}
			if err != nil {
				t.Fatal(err)
			}
			if !draft.Plan.PlannedFinishAt.Equal(tc.finish) {
				t.Fatalf("finish %v, want %v", draft.Plan.PlannedFinishAt, tc.finish)
			}
			for _, op := range draft.Operations {
				windows := ExpandCalendar(tc.versions, op.StartAt, op.StartAt, tz)
				covered := false
				for _, w := range windows {
					if !op.StartAt.Before(w.start) && !op.FinishAt.After(w.end) {
						covered = true
					}
				}
				if !covered {
					t.Fatalf("operation outside calendar: %+v", op)
				}
			}
		})
	}
}

func TestCalendarDateDoesNotShiftInNegativeTimezone(t *testing.T) {
	tz := time.FixedZone("UTC-8", -8*3600)
	versions := []model.CalendarVersion{{EffectiveFrom: calendarDate("2099-01-01"), Days: calendarDays("09:00", "10:00")}, {EffectiveFrom: calendarDate("2099-01-02")}}
	day := time.Date(2099, 1, 1, 0, 0, 0, 0, tz)
	if windows := ExpandCalendar(versions, day, day, tz); len(windows) != 1 {
		t.Fatalf("future calendar applied a day early: %v", windows)
	}
}
