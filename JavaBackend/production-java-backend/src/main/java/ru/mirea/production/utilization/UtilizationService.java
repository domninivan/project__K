package ru.mirea.production.utilization;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.*;
import ru.mirea.production.security.CurrentActor;
import ru.mirea.production.user.entity.Role;
import static ru.mirea.production.utilization.UtilizationDtos.*;

@Service
public class UtilizationService {
    private final RestClient go;
    private final ObjectMapper json;
    public UtilizationService(RestClient goRestClient,ObjectMapper json) { this.go=goRestClient;this.json=json; }
    public Summary summary(OffsetDateTime from,OffsetDateTime to,Integer machine,String type) {
        CurrentActor.require(Role.PLANNER);
        return summaryRequest(from,to,machine,type);
    }
    public Summary report(OffsetDateTime from,OffsetDateTime to,Integer machine,String type) {
        CurrentActor.require(Role.PLANNER,Role.ADMIN);
        return summaryRequest(from,to,machine,type);
    }
    private Summary summaryRequest(OffsetDateTime from,OffsetDateTime to,Integer machine,String type) {
        var result=request("/api/utilization",from,to,machine,type,Summary.class);
        if(result.workCenters()==null || result.totals()==null || result.planningRevision()==null || result.calculatedAt()==null || result.timezone()==null)
            throw error(502,"GO_INVALID_RESPONSE","Go вернул неполную сводку");
        return result;
    }
    public Days days(int id,OffsetDateTime from,OffsetDateTime to) {
        CurrentActor.require(Role.PLANNER);
        var result=request("/api/work-centers/"+id+"/utilization/days",from,to,id,null,Days.class);
        if(result.workCenterId()!=id || result.days()==null || result.totals()==null || result.planningRevision()==null)
            throw error(502,"GO_INVALID_RESPONSE","Go вернул неполную детализацию");
        return result;
    }
    public Schedule schedule(OffsetDateTime from,OffsetDateTime to,Integer machine,String type) {
        CurrentActor.require(Role.PLANNER);
        var result=request("/api/schedule",from,to,machine,type,Schedule.class);
        if(result.workCenters()==null || result.planningRevision()==null || result.timezone()==null || result.calculatedAt()==null)
            throw error(502,"GO_INVALID_RESPONSE","Go вернул неполный график");
        return result;
    }
    // Go calculates every response in its own consistent snapshot. No Java DB transaction.
    private <T> T request(String path,OffsetDateTime from,OffsetDateTime to,Integer machine,String type,Class<T> target) {
        if(from==null || to==null || !from.isBefore(to) || Duration.between(from,to).compareTo(Duration.ofDays(366))>0
                || (machine!=null && machine<=0) || (type!=null && !Set.of("CUTTING","TURNING","MILLING","GRINDING","DRILLING","INSPECTION").contains(type)))
            throw error(400,"INVALID_REQUEST","Проверьте период (до 366 суток) и фильтры");
        try {
            T result=go.get().uri(builder->{
                var params=new HashMap<String,Object>();params.put("from",from.format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME));params.put("to",to.format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME));
                builder.path(path).queryParam("from","{from}").queryParam("to","{to}");
                if(machine!=null) builder.queryParam("workCenterId",machine);
                if(type!=null) builder.queryParam("operationType",type);
                return builder.build(params);
            }).retrieve().body(target);
            if(result==null) throw error(502,"GO_INVALID_RESPONSE","Go вернул пустой ответ");
            return result;
        } catch(RestClientResponseException ex) {
            int status=ex.getStatusCode().value();
            if(status==400 || status==404 || status==409) {
                String code=status==400?"INVALID_REQUEST":status==404?"NOT_FOUND":"CONFLICT";
                String message="Сервис планирования отклонил запрос";
                var details=new HashMap<String,Object>();
                try {
                    var data=json.readTree(ex.getResponseBodyAsString());
                    if(data.hasNonNull("code")) code=data.get("code").asText();
                    if(data.hasNonNull("message")) message=data.get("message").asText();
                    else if(data.hasNonNull("error")) message=data.get("error").asText();
                    for(String key:List.of("planId","scheduledOperationId")) if(data.hasNonNull(key)) details.put(key,data.get(key).asLong());
                } catch(Exception ignored) {}
                throw new UtilizationException(status,code,message,details);
            }
            throw error(502,"GO_ERROR","Ошибка сервиса планирования");
        } catch(ResourceAccessException ex) { throw error(503,"GO_UNAVAILABLE","Сервис планирования недоступен"); }
        catch(RestClientException ex) { throw error(502,"GO_INVALID_RESPONSE","Нечитаемый ответ Go"); }
    }
    private UtilizationException error(int status,String code,String message) { return new UtilizationException(status,code,message,Map.of()); }
}
