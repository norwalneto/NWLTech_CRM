package nwltech.crm.backendjava.modules.dashboard.domain;
import java.util.Map;
public record DashboardMetrics(Map<String,Integer> etapas,int tarefasAbertas){
    public int total(){return etapas.values().stream().mapToInt(Integer::intValue).sum();}
    public int fechados(){return etapas.getOrDefault("FECHADO",0);}
    public int perdidos(){return etapas.getOrDefault("PERDIDO",0);}
    public int emAndamento(){return total()-fechados()-perdidos();}
    public double taxaFechamento(){return total()==0?0:fechados()*100.0/total();}
}

