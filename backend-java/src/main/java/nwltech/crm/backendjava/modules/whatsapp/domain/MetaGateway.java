package nwltech.crm.backendjava.modules.whatsapp.domain;
import java.util.Map;
public interface MetaGateway{
    boolean enabled();String version();void requireEnabled();
    Map<String,Object> get(String path,String token,Map<String,?> query);
    Map<String,Object> post(String path,String token,Map<String,?> data);
}

