package nwltech.crm.backendjava.modules.tasks.domain;
import java.util.List;
public interface TaskRepository{
    List<Task> list(String company);
    boolean insert(Task task);
    boolean changeStatus(String company,String id,TaskStatus status);
    boolean hasOpenWithPrefix(String company,String dedupePrefix);
}

