package nwltech.crm.backendjava.modules.companies.domain;
import java.util.Optional;
public interface BusinessCatalogRepository {
    Optional<String> read(String company);
    void lock(String company);
    void save(String company,String json);
}
