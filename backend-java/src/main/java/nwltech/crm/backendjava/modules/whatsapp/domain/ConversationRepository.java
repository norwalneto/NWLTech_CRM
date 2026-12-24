package nwltech.crm.backendjava.modules.whatsapp.domain;
import java.util.*;
public interface ConversationRepository{
    void lockCompany(String company);
    Optional<Conversation> find(String company,String id);
    Optional<Conversation> findContact(String company,String contactKey,String bsuid);
    List<Conversation> list(String company,String state);
    void insert(Conversation c);
    void linkLead(String company,String id,String lead);
    void linkPhone(String company,String id,String key,String phone);
    void linkBusinessId(String company,String id,String bsuid);
    Optional<Message> findByMetaId(String company,String metaId);
    List<Message> messages(String company,String conversation);
    Optional<Message> latest(String company,String conversation);
    int unread(String company,String conversation,long readId);
    boolean containsMessage(String company,String conversation,long messageId);
    void insertMessage(Message message);
    void updateLastEvent(String company,String conversation,long instant);
    void reopen(String company,String conversation,long instant);
    void markRead(String company,String conversation,long messageId);
    boolean archive(String company,String conversation,boolean archived,Long archivedAt,String reason);
    boolean pause(String company,String conversation,boolean paused);
    void delivery(String company,String metaId,String state);
}


