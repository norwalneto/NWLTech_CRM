package nwltech.crm.backendjava.modules.search.domain;
import java.util.*;
public interface SearchProvider{
    Map<String,Object> search(SearchCriteria criteria);
}

