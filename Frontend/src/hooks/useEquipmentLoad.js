import { useCallback, useEffect, useRef, useState } from "react";
import {
  getEquipmentSchedule,
  getEquipmentUtilization,
  getEquipmentUtilizationDays,
  getPlannerWorkCenters,
} from "../api/equipmentApi.js";
import {
  addDays,
  moscowDayExclusiveEnd,
  moscowDayStart,
  todayInMoscow,
} from "../utils/moscowDate.js";
import { equipmentErrorMessage } from "../utils/equipmentData.js";

const MAX_PERIOD_DAYS = 366;
const DAY_MS = 86400000;

function defaultFilters() {
  const from = todayInMoscow();
  return {
    from,
    to: addDays(from, 6),
    workCenterId: "",
    operationType: "",
  };
}

function periodLengthInDays(from, to) {
  if (!from || !to) return NaN;
  const start = Date.parse(`${from}T00:00:00Z`);
  const end = Date.parse(`${to}T00:00:00Z`);
  if (!Number.isFinite(start) || !Number.isFinite(end)) return NaN;
  return Math.round((end - start) / DAY_MS) + 1;
}

// Состояние общего экрана загрузки.
//
// from/to в форме — календарные даты, обе включительно. В API уходят
// RFC3339 с +03:00: from = начало дня, to = начало следующего дня
// (исключающая граница). Запоздавшие ответы отменяются AbortController.
export function useEquipmentLoad() {
  const initial = useRef(defaultFilters());
  const [filters, setFilters] = useState(initial.current);
  const [appliedFilters, setAppliedFilters] = useState(initial.current);

  const [workCenters, setWorkCenters] = useState([]);
  const [workCentersLoading, setWorkCentersLoading] = useState(true);
  const [workCentersError, setWorkCentersError] = useState(null);

  const [utilization, setUtilization] = useState(null);
  const [schedule, setSchedule] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);
  const [errorCode, setErrorCode] = useState(null);
  const [errorDetails, setErrorDetails] = useState(null);
  const [revisionMismatch, setRevisionMismatch] = useState(false);

  const [daysState, setDaysState] = useState({
    workCenterId: null,
    loading: false,
    error: null,
    data: null,
  });

  const mounted = useRef(true);
  const requestSeq = useRef(0);
  const abortRef = useRef(null);
  const daysAbortRef = useRef(null);
  const appliedRef = useRef(appliedFilters);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      abortRef.current?.abort();
      daysAbortRef.current?.abort();
    };
  }, []);

  const buildParams = useCallback((source) => {
    return {
      from: moscowDayStart(source.from),
      to: moscowDayExclusiveEnd(source.to),
      workCenterId: source.workCenterId || undefined,
      operationType: source.operationType || undefined,
    };
  }, []);

  async function loadWorkCenters() {
    setWorkCentersLoading(true);
    setWorkCentersError(null);
    try {
      const data = await getPlannerWorkCenters();
      if (!mounted.current) return;
      setWorkCenters(Array.isArray(data) ? data : []);
    } catch (failure) {
      if (!mounted.current || failure?.name === "AbortError") return;
      setWorkCentersError(
        equipmentErrorMessage(failure, "Не удалось загрузить станки")
      );
    } finally {
      if (mounted.current) setWorkCentersLoading(false);
    }
  }

  // allowAutoRetry=true разрешает ровно один повтор при расхождении
  // planningRevision Ганта и таблицы. Второй вызов идёт с false, поэтому
  // бесконечного цикла нет.
  const load = useCallback(
    async (source, { allowAutoRetry = false } = {}) => {
      // Новый вызов отменяет предыдущий ещё до валидации периода, чтобы
      // запоздавший ответ старого периода не заменил новые данные.
      const request = ++requestSeq.current;
      abortRef.current?.abort();
      daysAbortRef.current?.abort();
      setLoading(false);

      const periodDays = periodLengthInDays(source.from, source.to);
      if (!source.from || !source.to || !Number.isFinite(periodDays) || periodDays < 1) {
        setError("Укажите корректный период: дата начала не позже даты окончания.");
        setErrorCode("INVALID_PERIOD");
        setErrorDetails(null);
        setUtilization(null);
        setSchedule(null);
        setDaysState({
          workCenterId: null,
          loading: false,
          error: null,
          data: null,
        });
        return;
      }
      if (periodDays > MAX_PERIOD_DAYS) {
        setError(`Период не должен превышать ${MAX_PERIOD_DAYS} суток.`);
        setErrorCode("PERIOD_TOO_LONG");
        setErrorDetails(null);
        setUtilization(null);
        setSchedule(null);
        setDaysState({
          workCenterId: null,
          loading: false,
          error: null,
          data: null,
        });
        return;
      }

      const controller = new AbortController();
      abortRef.current = controller;

      const params = buildParams(source);
      appliedRef.current = source;
      setAppliedFilters(source);

      setLoading(true);
      setError(null);
      setErrorCode(null);
      setErrorDetails(null);
      setRevisionMismatch(false);
      setDaysState({
        workCenterId: null,
        loading: false,
        error: null,
        data: null,
      });

      try {
        const [utilizationData, scheduleData] = await Promise.all([
          getEquipmentUtilization(params, { signal: controller.signal }),
          getEquipmentSchedule(params, { signal: controller.signal }),
        ]);
        if (request !== requestSeq.current || controller.signal.aborted) return;

        setUtilization(utilizationData);
        setSchedule(scheduleData);

        const utilizationRevision = utilizationData?.planningRevision;
        const scheduleRevision = scheduleData?.planningRevision;
        if (
          utilizationRevision != null &&
          scheduleRevision != null &&
          String(utilizationRevision) !== String(scheduleRevision)
        ) {
          if (allowAutoRetry) {
            load(source, { allowAutoRetry: false });
            return;
          }
          setRevisionMismatch(true);
        }
      } catch (failure) {
        if (failure?.name === "AbortError" || controller.signal.aborted) return;
        if (request !== requestSeq.current) return;

        setUtilization(null);
        setSchedule(null);
        setErrorCode(failure.code ?? null);
        setErrorDetails(failure.details ?? null);
        setError(
          equipmentErrorMessage(
            failure,
            failure.code === "SCHEDULE_INCONSISTENT"
              ? "Расписание противоречиво, проценты не рассчитаны"
              : "Не удалось загрузить загрузку оборудования"
          )
        );
      } finally {
        if (request === requestSeq.current && !controller.signal.aborted) {
          setLoading(false);
        }
      }
    },
    [buildParams]
  );

  useEffect(() => {
    loadWorkCenters();
    load(appliedRef.current, { allowAutoRetry: true });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  function applyFilters(next) {
    const source = next ?? filters;
    setFilters(source);
    load(source, { allowAutoRetry: true });
  }

  function retry() {
    load(appliedRef.current, { allowAutoRetry: true });
  }

  async function loadDays(workCenterId) {
    if (!workCenterId) return;
    const params = buildParams(appliedRef.current);

    daysAbortRef.current?.abort();
    const controller = new AbortController();
    daysAbortRef.current = controller;

    setDaysState({
      workCenterId,
      loading: true,
      error: null,
      data: null,
    });

    try {
      const data = await getEquipmentUtilizationDays(workCenterId, params, {
        signal: controller.signal,
      });
      if (controller.signal.aborted || !mounted.current) return;
      setDaysState({ workCenterId, loading: false, error: null, data });
    } catch (failure) {
      if (failure?.name === "AbortError" || controller.signal.aborted) return;
      if (!mounted.current) return;
      setDaysState({
        workCenterId,
        loading: false,
        error: equipmentErrorMessage(
          failure,
          "Не удалось загрузить детализацию по дням"
        ),
        data: null,
      });
    }
  }

  return {
    filters,
    setFilters,
    appliedFilters,
    workCenters,
    workCentersLoading,
    workCentersError,
    utilization,
    schedule,
    loading,
    error,
    errorCode,
    errorDetails,
    revisionMismatch,
    daysState,
    applyFilters,
    retry,
    loadDays,
  };
}
