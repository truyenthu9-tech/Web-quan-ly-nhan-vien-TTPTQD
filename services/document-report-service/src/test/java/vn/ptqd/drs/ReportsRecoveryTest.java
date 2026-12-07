package vn.ptqd.drs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.util.Map;
import java.time.Instant;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReportsRecoveryTest {
    @Test void catchesUpSnapshotsAndRetriesExhaustedOverdueJobs() throws Exception {
        String url=System.getenv("PTQD_ZALO_TEST_DB");
        Assumptions.assumeTrue(url!=null,"Requires isolated test database");
        var source=new DriverManagerDataSource(url,"postgres","");
        Flyway.configure().dataSource(source).load().migrate();
        var db=new JdbcTemplate(source);var json=new ObjectMapper();
        var jobs=new Jobs(db,json,2,90,5);
        var remote=mock(Remote.class);var delivery=mock(ZaloDelivery.class);
        var reports=new Reports(jobs,db,remote,delivery,"Asia/Ho_Chi_Minh","17:00",7);
        db.update("delete from job");
        try {
            Instant previous=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MINUTES).minusSeconds(180);
            jobs.add("overdue/"+previous,"OVERDUE",Map.of("asOf",previous.toString()));
            reports.tick();reports.tick();
            assertThat(db.queryForObject("select count(*) from job where job_type='OVERDUE'",Integer.class)).isEqualTo(4);
            var claim=jobs.claim().orElseThrow();
            jobs.fail(new Jobs.Claim(claim.id(),claim.lease(),claim.type(),claim.payload(),2),"NETWORK",true,false);
            assertThat(db.queryForObject("select status from job where id=?",String.class,claim.id())).isEqualTo("RETRY");
            assertThat(db.queryForObject("select attempts from job where id=?",Integer.class,claim.id())).isZero();
            when(remote.progress(anyString())).thenThrow(new IllegalStateException("Dependency down"));
            assertThatThrownBy(()->reports.overdue(json.readTree("{\"asOf\":\"2026-12-08T00:00:00Z\"}"))).isInstanceOf(IllegalStateException.class);
            verifyNoInteractions(delivery);
        } finally {db.update("delete from job");}
    }
}
