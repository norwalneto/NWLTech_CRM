package nwltech.crm.backendjava.modules.intelligence.infrastructure;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import nwltech.crm.backendjava.modules.intelligence.domain.IntelligenceEngine;
import nwltech.crm.backendjava.shared.infrastructure.python.WorkerClient;
@Component
@Profile({"dev","prod"})
public class PythonIntelligenceEngine implements IntelligenceEngine{
    private final WorkerClient worker;
    public PythonIntelligenceEngine(WorkerClient worker){this.worker=worker;}
    @Override public Map<String,Object> analyze(Map<String,Object> boundedContext){return worker.analyze(boundedContext);}
}


