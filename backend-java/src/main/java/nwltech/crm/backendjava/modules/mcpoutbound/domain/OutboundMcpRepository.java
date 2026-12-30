package nwltech.crm.backendjava.modules.mcpoutbound.domain;

import java.util.List;

public interface OutboundMcpRepository {
    void lockCompany(String company);
    List<OutboundMcpRegistration> list(String company);
    void create(String company, OutboundMcpRegistration registration);
    boolean update(String company, OutboundMcpRegistration registration);
    void clearSelection(String company);
    boolean select(String company, String id);
    boolean remove(String company, String id);
}
