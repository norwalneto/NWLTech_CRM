package nwltech.crm.backendjava.modules.leads.application;
import java.util.Map;
/** Public query contract for other CRM modules. */
public interface LeadLookup{
    boolean exists(String company,String id);
    Map<String,Object> get(String company,String id);
}

