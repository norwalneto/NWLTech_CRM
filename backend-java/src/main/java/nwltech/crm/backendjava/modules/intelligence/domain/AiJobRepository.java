package nwltech.crm.backendjava.modules.intelligence.domain;
import java.util.*;
public interface AiJobRepository{
    boolean enqueue(AiJob job,long now,int dailyLimit);
    Optional<AiJob> claimNext();
    void saveInsight(AiInsight insight);
    void finish(AiJob job,String status);
    List<AiInsight> insights(String company);
}

