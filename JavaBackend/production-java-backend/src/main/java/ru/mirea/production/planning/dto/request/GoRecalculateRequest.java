package ru.mirea.production.planning.dto.request;
public record GoRecalculateRequest(String commandId,Integer previousPlanId,PlanningRequest planningRequest) {}
