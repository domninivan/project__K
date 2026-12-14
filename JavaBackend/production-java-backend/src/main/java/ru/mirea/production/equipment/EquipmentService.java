package ru.mirea.production.equipment;

import java.time.*;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;
import org.springframework.web.client.*;
import ru.mirea.production.equipment.dto.EquipmentDtos.*;
import ru.mirea.production.planning.client.GoPlanningClient;
import ru.mirea.production.planning.dto.response.WorkCenterResponse;
import ru.mirea.production.security.CurrentActor;
import ru.mirea.production.user.entity.Role;

@Service
public class EquipmentService {
    private final GoPlanningClient go;
    private final ObjectMapper json;
    private final Validator validator;
    public EquipmentService(GoPlanningClient go, ObjectMapper json, Validator validator) {
        this.go=go;this.json=json;this.validator=validator;
    }
    public List<WorkCenterResponse> list(boolean all) { return call(() -> go.getAdminWorkCenters(all)); }
    public WorkCenterResponse get(int id) { id(id);return call(() -> go.getWorkCenter(id)); }
    public WorkCenterResponse create(Create request) { validate(request);return call(() -> go.createWorkCenter(request)); }
    public WorkCenterResponse update(int id, Update request) { id(id);validate(request);return call(() -> go.updateWorkCenter(id,request)); }
    public WorkCenterResponse archive(int id, Archive request) { id(id);validate(request);return call(() -> go.archiveWorkCenter(id,request)); }
    public Calendar calendar(int id, LocalDate on) {
        id(id);
        LocalDate date=on==null?LocalDate.now(ZoneId.of("Europe/Moscow")):on;
        return call(() -> {
            var before=go.getWorkCenter(id);
            var calendar=go.getWorkCenterCalendar(id,date);
            var after=go.getWorkCenter(id);
            if (before==null || after==null || calendar==null || before.version()==null || after.version()==null
                    || calendar.days()==null || !Integer.valueOf(id).equals(calendar.workCenterId()))
                throw new EquipmentApiException(502,"GO_INVALID_RESPONSE","Go вернул неполные данные календаря");
            if (!Objects.equals(before.version(),after.version()))
                throw new EquipmentApiException(409,"VERSION_CONFLICT","Календарь изменился во время чтения. Обновите данные");
            return new Calendar(calendar.workCenterId(),calendar.timezone(),calendar.days(),after.version(),date);
        });
    }
    public Preview preview(int id, CalendarChange request) { id(id);calendarRequest(request);return call(() -> go.previewWorkCenterCalendar(id,request)); }
    public Applied apply(int id, CalendarChange request) { id(id);calendarRequest(request);return call(() -> go.applyWorkCenterCalendar(id,request)); }
    private void calendarRequest(CalendarChange request) {
        validate(request);
        if (request.effectiveFrom().isBefore(LocalDate.now(ZoneId.of("Europe/Moscow"))))
            throw new EquipmentApiException(400,"INVALID_REQUEST","Дата действия не может быть в прошлом (МСК)");
    }
    private void id(int id) { CurrentActor.require(Role.ADMIN);if(id<=0) throw new EquipmentApiException(400,"INVALID_REQUEST","ID станка должен быть положительным"); }
    private void validate(Object request) {
        CurrentActor.require(Role.ADMIN);
        if(request==null || !validator.validate(request).isEmpty()) throw new EquipmentApiException(400,"INVALID_REQUEST","Проверьте поля запроса");
    }
    // Go owns the data and transaction. No Java DB transaction or automatic retry around HTTP.
    private <T> T call(Supplier<T> command) {
        CurrentActor.require(Role.ADMIN);
        try {
            T result=command.get();
            if(result==null) throw new EquipmentApiException(502,"GO_INVALID_RESPONSE","Go вернул пустой ответ");
            return result;
        } catch(RestClientResponseException ex) {
            int status=ex.getStatusCode().value();
            if(status==400 || status==404 || status==409) {
                String code=status==404?"NOT_FOUND":status==409?"CONFLICT":"INVALID_REQUEST";
                String message="Сервис планирования отклонил запрос";
                try {
                    var data=json.readTree(ex.getResponseBodyAsString());
                    if(data.hasNonNull("code")) code=data.get("code").asText();
                    if(data.hasNonNull("message")) message=data.get("message").asText();
                    else if(data.hasNonNull("error")) message=data.get("error").asText();
                } catch(Exception ignored) {}
                throw new EquipmentApiException(status,code,message);
            }
            throw new EquipmentApiException(502,"GO_ERROR","Сервис планирования вернул ошибку");
        } catch(ResourceAccessException ex) {
            throw new EquipmentApiException(503,"GO_UNAVAILABLE","Сервис планирования недоступен. Результат команды может требовать сверки");
        } catch(RestClientException ex) {
            throw new EquipmentApiException(502,"GO_INVALID_RESPONSE","Не удалось прочитать ответ сервиса планирования");
        }
    }
}
