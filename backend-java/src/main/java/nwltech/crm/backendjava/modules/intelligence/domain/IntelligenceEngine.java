package nwltech.crm.backendjava.modules.intelligence.domain;
import java.util.Map;
public interface IntelligenceEngine{
    Map<String,Object> analyze(Map<String,Object> boundedContext);
}

