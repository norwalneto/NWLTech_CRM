package nwltech.crm.backendjava.modules.leads.domain;

import java.util.*;

public interface LeadRepository{
    List<Lead> find(String company,LeadStage stage,String city,String niche,boolean noSite);
    Optional<Lead> findById(String company,String id);
    Optional<Lead> findByPhone(String company,String phoneKey);
    void insert(Lead lead);
    void update(Lead lead);
    boolean delete(String company,String id);
    int deleteWithoutPhone(String company);
    class Conflict extends RuntimeException{}
}

