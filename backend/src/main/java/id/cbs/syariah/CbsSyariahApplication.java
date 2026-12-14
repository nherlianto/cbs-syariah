package id.cbs.syariah;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.modulith.Modulithic;

@Modulithic(sharedModules = "shared")
@SpringBootApplication
public class CbsSyariahApplication {

    public static void main(String[] args) {
        SpringApplication.run(CbsSyariahApplication.class, args);
    }

    /** Wall-clock time for timestamps such as audit entries; "today" comes from the business date. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
