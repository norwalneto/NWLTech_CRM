package nwltech.crm.backendjava.modules.companies.domain;
import java.util.Optional;
public interface CompanyRepository{
    Optional<CompanyProfile> find(String id);
    void update(CompanyProfile profile);
    record Logo(String mime,byte[] bytes){}
    boolean hasLogo(String id);
    Optional<Logo> findLogo(String id);
    void saveLogo(String id,Logo logo);
    void removeLogo(String id);
}

