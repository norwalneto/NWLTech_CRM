package nwltech.crm.backendjava.modules.search.infrastructure;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import nwltech.crm.backendjava.modules.search.domain.*;
import nwltech.crm.backendjava.shared.infrastructure.python.WorkerClient;
@Component
@Profile({"dev","prod"})
public class PythonSearchProvider implements SearchProvider{
    private final WorkerClient worker;
    public PythonSearchProvider(WorkerClient worker){this.worker=worker;}
    @Override public Map<String,Object> search(SearchCriteria criteria){return worker.search(criteria.wire());}
}


