package vn.ptqd.drs;

import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;
import jakarta.annotation.PreDestroy;
import java.util.UUID;
import java.util.concurrent.*;

@Component
class Worker {
    final Jobs jobs;final Imports imports;final Reports reports;
    final ScheduledExecutorService heartbeat=Executors.newSingleThreadScheduledExecutor();
    Worker(Jobs jobs,Imports imports,Reports reports){this.jobs=jobs;this.imports=imports;this.reports=reports;}
    @PreDestroy void close(){heartbeat.shutdownNow();}
    @Scheduled(fixedDelayString="${DRS_WORKER_DELAY_MS:500}")
    public void run(){
        jobs.claim().ifPresent(c->{
            int heartbeatSeconds=jobs.heartbeatSeconds();
            var renewal=heartbeat.scheduleAtFixedRate(()->jobs.renew(c),heartbeatSeconds,heartbeatSeconds,TimeUnit.SECONDS);
            try {
                Runnable persist=switch(c.type()){
                    case "EXTRACT" -> imports.extract(UUID.fromString(c.payload().path("batchId").asText()));
                    case "COMMIT" -> imports.commit(c.payload());
                    case "WEEKLY" -> reports.weekly(c.payload());
                    case "OVERDUE" -> reports.overdue(c.payload());
                    default -> throw Remote.error(422,"Loại công việc không hợp lệ");
                };
                jobs.finish(c,persist);
            } catch(HttpClientErrorException | ResponseStatusException e){
                int status=e instanceof HttpClientErrorException h?h.getStatusCode().value():((ResponseStatusException)e).getStatusCode().value();
                boolean review=c.type().equals("COMMIT") && (status==409 || status==422);
                jobs.fail(c,"HTTP_"+status,status==429 || status>=500,review);
            } catch(Exception e){jobs.fail(c,"PROCESSING_ERROR",true,false);}
            finally {renewal.cancel(false);}
        });
    }
}
