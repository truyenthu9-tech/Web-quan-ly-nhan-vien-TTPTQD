package vn.ptqd.drs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.nio.file.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ZaloDeliveryTest {
    @TempDir Path directory;
    @Test void persistsDeduplicatesRetriesAndQuarantinesInterruptedSends() throws Exception {
        String url=System.getenv("PTQD_ZALO_TEST_DB");
        Assumptions.assumeTrue(url!=null,"Requires isolated test database");
        var source=new DriverManagerDataSource(url,"postgres","");
        Flyway.configure().dataSource(source).load().migrate();
        var db=new JdbcTemplate(source);
        var json=new ObjectMapper();
        UUID director=UUID.randomUUID(),notice=UUID.randomUUID();
        var mapping=directory.resolve("recipients.json");
        Files.writeString(mapping,json.writeValueAsString(Map.of(director.toString(),Map.of("verified",true,"chatId","fake-chat"))));
        var remote=mock(Remote.class);var bot=mock(ZaloBot.class);
        when(remote.directors()).thenReturn(json.readTree("[{\"id\":\""+director+"\"}]"));
        when(bot.send(anyString(),anyString())).thenReturn(new ZaloBot.Result("RETRY",null,"CONNECT_FAILED"),new ZaloBot.Result("SENT","fake-message",null));
        var delivery=new ZaloDelivery(db,json,bot,remote,true,mapping.toString(),"12:00","Asia/Ho_Chi_Minh","");
        try {
            db.update("insert into notification(id,recipient_id,notification_key,type,payload,delivery_status) values(?,?,?,'OVERDUE',?::jsonb,'DELIVERED')",notice,director,"test/"+notice,
                    "{\"employeeName\":\"Giả A\",\"projectName\":\"Dự án giả\",\"stepNo\":4,\"total\":20,\"green\":12,\"deadline\":\"2026-12-08T00:00:00Z\"}");
            delivery.enqueue(notice,director);delivery.enqueue(notice,director);
            assertThat(db.queryForObject("select count(*) from zalo_delivery where notification_id=?",Integer.class,notice)).isEqualTo(1);
            delivery.tick();assertThat(status(db,notice)).isEqualTo("PENDING");
            verifyNoInteractions(bot);
            db.update("update zalo_delivery set next_run_at=now() where notification_id=?",notice);
            delivery.tick();assertThat(status(db,notice)).isEqualTo("RETRY");
            db.update("update zalo_delivery set next_run_at=now() where notification_id=?",notice);
            // Recreate the sender to simulate restart with a durable retry pending.
            new ZaloDelivery(db,json,bot,remote,true,mapping.toString(),"12:00","Asia/Ho_Chi_Minh","").tick();
            delivery.tick();assertThat(status(db,notice)).isEqualTo("SENT");
            verify(bot,times(2)).send(anyString(),anyString());
            db.update("update zalo_delivery set status='SENDING',started_at=now()-interval '2 minutes' where notification_id=?",notice);
            delivery.tick();assertThat(status(db,notice)).isEqualTo("UNKNOWN");
            delivery.tick();verify(bot,times(2)).send(anyString(),anyString());
        } finally {
            db.update("delete from zalo_delivery where notification_id=?",notice);
            db.update("delete from notification where id=?",notice);
        }
    }
    private String status(JdbcTemplate db,UUID notice){return db.queryForObject("select status from zalo_delivery where notification_id=?",String.class,notice);}

    @Test void queuesNewAlertsForTheNextLocalNoon(){
        var zone=java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        var noon=java.time.LocalTime.NOON;
        assertThat(ZaloDelivery.nextSend(java.time.Instant.parse("2026-12-08T04:59:00Z"),noon,zone)).isEqualTo(java.time.Instant.parse("2026-12-08T05:00:00Z"));
        assertThat(ZaloDelivery.nextSend(java.time.Instant.parse("2026-12-08T05:00:00Z"),noon,zone)).isEqualTo(java.time.Instant.parse("2026-12-08T05:00:00Z"));
        assertThat(ZaloDelivery.nextSend(java.time.Instant.parse("2026-12-08T05:00:01Z"),noon,zone)).isEqualTo(java.time.Instant.parse("2026-12-09T05:00:00Z"));
    }
}
