package nwltech.crm.backendjava.modules.dashboard.application;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import nwltech.crm.backendjava.modules.dashboard.domain.DashboardRepository;
@Service
@Profile({"dev","prod"})
public class DashboardService{
    private final DashboardRepository repository;
    public DashboardService(DashboardRepository repository){this.repository=repository;}
    public void verifyStorage(){repository.verifyStorage();}
    public void verifyReadiness(){repository.verifyReadiness();}
    public Map<String,Object> panel(String company){
        var m=repository.metrics(company);
        return Map.of("total",m.total(),"em_andamento",m.emAndamento(),"fechados",m.fechados(),"perdidos",m.perdidos(),"taxa_fechamento",m.taxaFechamento(),"etapas",m.etapas(),"tarefas_abertas",m.tarefasAbertas());
    }
}


