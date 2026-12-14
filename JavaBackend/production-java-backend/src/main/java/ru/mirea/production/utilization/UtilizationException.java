package ru.mirea.production.utilization;
import java.util.Map;
public class UtilizationException extends RuntimeException {
    public final int status;
    public final Map<String,Object> body;
    public UtilizationException(int status,String code,String message,Map<String,Object> details) {
        super(message);this.status=status;
        var data=new java.util.LinkedHashMap<String,Object>(details);
        data.put("status",status);data.put("code",code);data.put("message",message);body=Map.copyOf(data);
    }
}
