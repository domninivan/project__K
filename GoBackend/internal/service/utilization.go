package service

import (
	"context"
	"math"
	"sort"
	"time"

	"github.com/domninivan/project__K/GoBackend/internal/model"
	"github.com/domninivan/project__K/GoBackend/internal/port"
)

// Чистые функции расчёта загрузки (#63). Никакой БД внутри: данные
// поставляет оркестрация. Используются и экраном планировщика, и отчётом
// 1С «Использование производственных мощностей за период» — один расчёт,
// одинаковые цифры.

// ClipInterval — пересечение полуинтервала [w.start, w.end) с [clip.start,
// clip.end); пустой результат -> nil.
func ClipInterval(w, clip timeWindow) []timeWindow {
	start := maxTime(w.start, clip.start)
	end := minTime(w.end, clip.end)
	if !start.Before(end) {
		return nil
	}
	return []timeWindow{{start: start, end: end}}
}

// SplitIntervalByLocalDay — режет интервал на куски по локальным полуночам
// tz (куски не пересекают границу суток; [start, end) -> несколько окон).
func SplitIntervalByLocalDay(w timeWindow, tz *time.Location) []timeWindow {
	if tz == nil || !w.start.Before(w.end) {
		return nil
	}
	out := make([]timeWindow, 0, 2)
	day := dateIn(w.start, tz)
	for day.Before(w.end) {
		next := day.AddDate(0, 0, 1)
		end := next
		if w.end.Before(end) {
			end = w.end
		}
		start := day
		if w.start.After(start) {
			start = w.start
		}
		if start.Before(end) {
			out = append(out, timeWindow{start: start, end: end})
		}
		day = next
	}
	return out
}

// MergeIntervals — сортирует и сливает пересекающиеся/смежные
// полуинтервалы ([1,2) и [2,3) дают [1,3): фонд — объединение окон).
func MergeIntervals(in []timeWindow) []timeWindow {
	if len(in) == 0 {
		return nil
	}
	sorted := make([]timeWindow, len(in))
	copy(sorted, in)
	sort.Slice(sorted, func(i, j int) bool {
		if sorted[i].start.Equal(sorted[j].start) {
			return sorted[i].end.Before(sorted[j].end)
		}
		return sorted[i].start.Before(sorted[j].start)
	})
	out := []timeWindow{sorted[0]}
	for _, w := range sorted[1:] {
		last := &out[len(out)-1]
		if !w.start.After(last.end) {
			if w.end.After(last.end) {
				last.end = w.end
			}
			continue
		}
		out = append(out, w)
	}
	return out
}

// IntersectIntervals — попарные пересечения двух СЛИТЫХ наборов
// полуинтервалов (двух указателей, оба отсортированы и не пересекаются
// внутри себя).
func IntersectIntervals(a, b []timeWindow) []timeWindow {
	out := make([]timeWindow, 0, len(a))
	i, j := 0, 0
	for i < len(a) && j < len(b) {
		start := maxTime(a[i].start, b[j].start)
		end := minTime(a[i].end, b[j].end)
		if start.Before(end) {
			out = append(out, timeWindow{start: start, end: end})
		}
		if a[i].end.Before(b[j].end) {
			i++
		} else {
			j++
		}
	}
	return out
}

func maxTime(a, b time.Time) time.Time {
	if a.After(b) {
		return a
	}
	return b
}

func minTime(a, b time.Time) time.Time {
	if a.Before(b) {
		return a
	}
	return b
}

// seconds — длительность полуинтервала в целых секундах (без округления:
// данные планировщика минутные, доли секунды не возникают).
func seconds(w timeWindow) int64 {
	return int64(w.end.Sub(w.start) / time.Second)
}

// workingWindows — фонд станка внутри периода: раскрытие версий календаря
// (ExpandCalendar из #59, дни перебираются включительно), обрезка архивного
// станка моментом archived_at (прошлый фонд сохраняется, будущего нет) и
// жёсткая обрезка до [from, to) — у крайних дней периода учитывается только
// часть суток внутри периода.
func workingWindows(input model.UtilizationInput, wc model.WorkCenter,
	from, to time.Time, tz *time.Location) []timeWindow {
	windows := ExpandCalendar(input.Versions[wc.ID], from, to, tz)
	if !wc.Active && wc.ArchivedAt != nil {
		clipped := make([]timeWindow, 0, len(windows))
		for _, w := range windows {
			if !w.start.Before(*wc.ArchivedAt) {
				continue // окно целиком после отключения
			}
			end := w.end
			if end.After(*wc.ArchivedAt) {
				end = *wc.ArchivedAt
			}
			if end.After(w.start) {
				clipped = append(clipped, timeWindow{start: w.start, end: end})
			}
		}
		windows = clipped
	}
	// Период [from, to): фонд за его пределами не считается.
	return IntersectIntervals(MergeIntervals(windows), []timeWindow{{start: from, end: to}})
}

// CalculateUtilization — ядро расчёта (#63): фонд и занятость по станкам
// и итог. availableSeconds — объединение рабочих окон внутри периода;
// acceptedSeconds/proposedSeconds — длительности операций активных планов
// (PROPOSED/ACCEPTED) внутри рабочих окон и периода; freeSeconds =
// available − accepted − proposed; utilizationPercent = 100×(acc+prop)/
// available (округление до 2 знаков только здесь, в DTO; при нулевом фонде
// — nil). Пересечение активных операций одного станка или операция вне
// рабочих окон -> *model.InconsistentScheduleError (409
// SCHEDULE_INCONSISTENT), данные не маскируются обрезкой до 100%.
func CalculateUtilization(input model.UtilizationInput, from, to time.Time,
	tz *time.Location) ([]model.UtilizationWorkCenter, model.UtilizationTotals, error) {

	period := timeWindow{start: from, end: to}
	rows := make([]model.UtilizationWorkCenter, 0, len(input.WorkCenters))
	total := model.UtilizationTotals{}

	// Операции по станкам (SQL уже отсортировал по work_center_id, start_at).
	opsByWC := make(map[int64][]model.ScheduledOperationView)
	for _, op := range input.Operations {
		opsByWC[op.ScheduledOperation.WorkCenterID] =
			append(opsByWC[op.ScheduledOperation.WorkCenterID], op)
	}

	for _, wc := range input.WorkCenters {
		fund := workingWindows(input, wc, from, to, tz)

		// Занятость: операции внутри фонда и периода + проверка согласованности.
		merged := make([]timeWindow, 0)
		for _, op := range opsByWC[wc.ID] {
			opWin := timeWindow{start: op.ScheduledOperation.StartAt, end: op.ScheduledOperation.FinishAt}
			// 1) Пересечение активных операций одного станка запрещено.
			for _, m := range merged {
				if m.start.Before(opWin.end) && opWin.start.Before(m.end) {
					return nil, model.UtilizationTotals{}, &model.InconsistentScheduleError{
						PlanID:               op.PlanID,
						ScheduledOperationID: op.ScheduledOperation.ID,
						Reason:               "operations of the same work center overlap",
					}
				}
			}
			// 2) Операция обязана лежать в рабочих окнах: весь кусок внутри
			// периода должен быть внутри фонда.
			inPeriod := IntersectIntervals([]timeWindow{opWin}, []timeWindow{period})
			inFund := IntersectIntervals(inPeriod, fund)
			var want, got int64
			for _, w := range inPeriod {
				want += seconds(w)
			}
			for _, w := range inFund {
				got += seconds(w)
			}
			if want != got {
				return nil, model.UtilizationTotals{}, &model.InconsistentScheduleError{
					PlanID:               op.PlanID,
					ScheduledOperationID: op.ScheduledOperation.ID,
					Reason:               "scheduled operation is outside the work center working windows",
				}
			}
			merged = append(merged, inFund...)
		}
		merged = MergeIntervals(merged)

		row := model.UtilizationWorkCenter{
			WorkCenterID:    wc.ID,
			WorkCenterCode:  wc.Code,
			WorkCenterTitle: wc.Title,
		}
		for _, w := range fund {
			row.AvailableSeconds += seconds(w)
		}
		for _, op := range opsByWC[wc.ID] {
			switch op.PlanStatus {
			case model.PlanStatusAccepted:
				row.AcceptedSeconds += statusSeconds(op, fund, []timeWindow{period})
			case model.PlanStatusProposed:
				row.ProposedSeconds += statusSeconds(op, fund, []timeWindow{period})
			}
		}
		row.FreeSeconds = row.AvailableSeconds - row.AcceptedSeconds - row.ProposedSeconds
		row.UtilizationPercent = percentOf(row.AvailableSeconds, row.AcceptedSeconds+row.ProposedSeconds)
		rows = append(rows, row)

		total.AvailableSeconds += row.AvailableSeconds
		total.AcceptedSeconds += row.AcceptedSeconds
		total.ProposedSeconds += row.ProposedSeconds
	}
	total.FreeSeconds = total.AvailableSeconds - total.AcceptedSeconds - total.ProposedSeconds
	total.UtilizationPercent = percentOf(total.AvailableSeconds, total.AcceptedSeconds+total.ProposedSeconds)
	return rows, total, nil
}

// statusSeconds — длительность кусков операции внутри фонда и периода.
func statusSeconds(op model.ScheduledOperationView, fund, period []timeWindow) int64 {
	opWin := timeWindow{start: op.ScheduledOperation.StartAt, end: op.ScheduledOperation.FinishAt}
	inPeriod := IntersectIntervals([]timeWindow{opWin}, period)
	inFund := IntersectIntervals(inPeriod, fund)
	var sum int64
	for _, w := range inFund {
		sum += seconds(w)
	}
	return sum
}

// percentOf — итоговое отношение сумм (не среднее процентов), 2 знака.
// Нулевой фонд -> nil (JSON null).
func percentOf(available, busy int64) *float64 {
	if available == 0 {
		return nil
	}
	v := math.Round(100*float64(busy)/float64(available)*100) / 100
	return &v
}

// AggregateUtilizationByDay — раскладка загрузки станка по дням в tz:
// фонд дня (с учётом архивной обрезки) и занятость внутри фонда дня.
// Дни с нулевым фондом возвращаются явно; у крайних дней периода
// учитывается только часть суток внутри [from, to). Дневные секунды
// сходятся с итогом за период.
func AggregateUtilizationByDay(input model.UtilizationInput, wc model.WorkCenter,
	ops []model.ScheduledOperationView, from, to time.Time, tz *time.Location) ([]model.UtilizationDay, model.UtilizationTotals, error) {

	fund := workingWindows(input, wc, from, to, tz)
	days := make([]model.UtilizationDay, 0)
	totals := model.UtilizationTotals{}

	// Дни перебираются по локальным полуночам, пока день пересекает
	// [from, to): у крайних дней в расчёт попадает только часть суток.
	for day := dateIn(from, tz); day.Before(to); day = day.AddDate(0, 0, 1) {
		dayEnd := day.AddDate(0, 0, 1)
		dayWin := timeWindow{start: day, end: dayEnd}

		d := model.UtilizationDay{Date: day.Format("2006-01-02")}
		for _, w := range IntersectIntervals(fund, []timeWindow{dayWin}) {
			d.AvailableSeconds += seconds(w)
		}
		for _, op := range ops {
			opWin := timeWindow{start: op.ScheduledOperation.StartAt, end: op.ScheduledOperation.FinishAt}
			piece := IntersectIntervals(IntersectIntervals([]timeWindow{opWin}, []timeWindow{dayWin}), fund)
			var busy int64
			for _, w := range piece {
				busy += seconds(w)
			}
			switch op.PlanStatus {
			case model.PlanStatusAccepted:
				d.AcceptedSeconds += busy
			case model.PlanStatusProposed:
				d.ProposedSeconds += busy
			}
		}
		d.FreeSeconds = d.AvailableSeconds - d.AcceptedSeconds - d.ProposedSeconds
		d.UtilizationPercent = percentOf(d.AvailableSeconds, d.AcceptedSeconds+d.ProposedSeconds)
		days = append(days, d)

		totals.AvailableSeconds += d.AvailableSeconds
		totals.AcceptedSeconds += d.AcceptedSeconds
		totals.ProposedSeconds += d.ProposedSeconds
	}
	totals.FreeSeconds = totals.AvailableSeconds - totals.AcceptedSeconds - totals.ProposedSeconds
	totals.UtilizationPercent = percentOf(totals.AvailableSeconds, totals.AcceptedSeconds+totals.ProposedSeconds)
	return days, totals, nil
}

// loadUtilizationSnapshot — читает input + revision ОДНИМ read-снимком
// (READ ONLY REPEATABLE READ): станки, календари, операции и revision
// согласованы; запись в этом снимке невозможна по построению.
func (s *Schedule) loadUtilizationSnapshot(ctx context.Context,
	from, to time.Time, filters model.UtilizationFilters) (int64, model.UtilizationInput, error) {

	var (
		revision int64
		input    model.UtilizationInput
	)
	load := func(tx port.Tx) error {
		in, err := s.repo.LoadUtilizationInput(ctx, tx, from, to, filters)
		if err != nil {
			return err
		}
		rev, err := s.repo.GetPlanningRevision(ctx, tx)
		if err != nil {
			return err
		}
		input = in
		revision = rev
		return nil
	}
	if s.readTx != nil {
		if err := s.readTx.WithReadTx(ctx, load); err != nil {
			return 0, input, err
		}
	} else if err := s.db.WithTx(ctx, load); err != nil {
		return 0, input, err
	}
	return revision, input, nil
}
