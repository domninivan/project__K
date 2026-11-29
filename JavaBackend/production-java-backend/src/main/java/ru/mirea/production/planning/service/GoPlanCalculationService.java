package ru.mirea.production.planning.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;
import ru.mirea.production.planning.client.GoPlanningClient;
import ru.mirea.production.planning.dto.response.ProductionPlanResponse;

@Service
public class GoPlanCalculationService {
    private final OrderRouteService routes;
    private final OrderPlanLinkService links;
    private final GoPlanningClient go;

    public GoPlanCalculationService(OrderRouteService routes, OrderPlanLinkService links, GoPlanningClient go) {
        this.routes = routes;
        this.links = links;
        this.go = go;
    }

    public ProductionPlanResponse calculate(int orderId) {
        var request = routes.preparePlan(orderId);
        if (!links.begin(orderId)) {
            try { return adopt(orderId); }
            catch (HttpClientErrorException.NotFound missing) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Результат предыдущего расчёта пока неизвестен. Новый расчёт не отправлен; проверьте план позже");
            }
        }

        try { return adopt(orderId); }
        catch (HttpClientErrorException.NotFound missing) { /* no previous plan; the first POST is safe */ }
        catch (RuntimeException failure) {
            links.notSentOrRejected(orderId);
            throw failure;
        }

        ProductionPlanResponse plan;
        try { plan = go.createPlan(request); }
        catch (HttpClientErrorException rejected) {
            int status = rejected.getStatusCode().value();
            if (status == 400 || status == 409) {
                links.notSentOrRejected(orderId); // definite rejection by the current Go API
                throw rejected;
            }
            return recover(orderId, rejected); // e.g. a proxy's 408 does not prove no commit
        }
        catch (RuntimeException uncertain) {
            return recover(orderId, uncertain);
        }
        try {
            links.link(orderId, plan);
            return plan;
        } catch (RuntimeException uncertain) {
            return recover(orderId, uncertain);
        }
    }

    public ProductionPlanResponse adopt(int orderId) {
        var plan = go.getOrderPlan(orderId);
        links.link(orderId, plan);
        return plan;
    }

    private ProductionPlanResponse recover(int orderId, RuntimeException original) {
        links.uncertain(orderId);
        try { return adopt(orderId); }
        catch (RuntimeException recoveryFailure) {
            original.addSuppressed(recoveryFailure);
            throw original;
        }
    }
}
