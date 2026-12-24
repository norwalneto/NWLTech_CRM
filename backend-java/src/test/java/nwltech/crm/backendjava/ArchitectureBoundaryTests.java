package nwltech.crm.backendjava;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ArchitectureBoundaryTests{
    @Test void moduleLayersArePresentAndControllersDoNotAccessJdbc()throws Exception{
        Path base=Path.of("src/main/java/nwltech/crm/backendjava/modules");
        for(String module:List.of("identity","companies","leads","tasks","dashboard","search","whatsapp","intelligence")){
            for(String layer:List.of("domain","application","infrastructure","web")){
                Path directory=base.resolve(module).resolve(layer);assertTrue(Files.isDirectory(directory),module+"/"+layer);
                try(var paths=Files.walk(directory)){
                    var java=paths.filter(f->f.toString().endsWith(".java")).toList();assertFalse(java.isEmpty(),module+"/"+layer+" empty");
                    for(Path path:java){String source=Files.readString(path);if("domain".equals(layer)){
                        assertFalse(source.contains("import org.springframework"),path.toString());
                        assertFalse(source.contains("import jakarta.servlet"),path.toString());
                    }
                    if("web".equals(layer)||"application".equals(layer))assertFalse(source.contains("import org.springframework.jdbc"),path.toString());
                    }
                }
            }
        }
    }
}

