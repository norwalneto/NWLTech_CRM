package nwltech.crm.backendjava.modules.intelligence.domain;
import java.util.*;
public interface AiSettingsRepository{
    Optional<AiSettings> find(String company);
    void save(String company,AiSettings settings);
    List<AiMaterial> materials(String company);
    Optional<AiMaterial> findMaterial(String company,String id);
    enum AddResult{ADDED,DUPLICATE,LIMIT}
    AddResult addMaterial(String company,AiMaterial material,int maxFiles);
    boolean removeMaterial(String company,String id);
}


