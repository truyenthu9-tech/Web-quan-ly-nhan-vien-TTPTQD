package vn.ptqd.drs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.nio.file.*;
import java.util.*;
import java.time.*;

@Component
class ZaloDelivery {
    private final boolean enabled;
    private final Map<UUID,String> recipients=new HashMap<>();
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final ZaloBot bot;
    private final Remote remote;
    private final LocalTime sendTime;
    private final ZoneId sendZone;
    private final Instant startAt;
    ZaloDelivery(JdbcTemplate db,ObjectMapper json,ZaloBot bot,Remote remote,
            @Value("${DRS_ZALO_ENABLED:false}") boolean enabled,
            @Value("${DRS_ZALO_RECIPIENTS_FILE:}") String recipientsFile,
            @Value("${DRS_ZALO_SEND_TIME:12:00}") String sendTime,
            @Value("${DRS_ZALO_SEND_ZONE:Asia/Ho_Chi_Minh}") String sendZone,
            @Value("${DRS_ZALO_START_DATE:}") String startDate){
        this.db=db;this.json=json;this.bot=bot;this.remote=remote;this.enabled=enabled;
        this.sendTime=LocalTime.parse(sendTime);this.sendZone=ZoneId.of(sendZone);
        this.startAt=startDate.isBlank()?null:LocalDate.parse(startDate).atStartOfDay(this.sendZone).toInstant();
        if(enabled) {
            try {
                var root=json.readTree(Files.readString(Path.of(recipientsFile)));
                root.fields().forEachRemaining(entry->{
                    var value=entry.getValue();
                    if(!value.path("verified").asBoolean() || value.path("chatId").asText().isBlank())
                        throw new IllegalArgumentException("Unverified recipient");
                    recipients.put(UUID.fromString(entry.getKey()),value.path("chatId").asText());
                });
                if(recipients.isEmpty()) throw new IllegalArgumentException("No recipients");
            } catch(Exception e){throw new IllegalStateException("Invalid private Zalo recipient configuration");}
        }
    }
    boolean enabled(){return enabled;}
    void enqueue(UUID notification,UUID recipient){
        if(enabled && recipients.containsKey(recipient)) db.update("""
            insert into zalo_delivery(id,notification_id,recipient_id,next_run_at) values(?,?,?,?)
            on conflict(notification_id,recipient_id) do nothing
            """,UUID.randomUUID(),notification,recipient,java.sql.Timestamp.from(nextSend(Instant.now(),sendTime,sendZone)));
    }

    static Instant nextSend(Instant created,LocalTime time,ZoneId zone){
        var local=created.atZone(zone);
        var scheduled=local.toLocalDate().atTime(time).atZone(zone);
        return (scheduled.isBefore(local)?scheduled.plusDays(1):scheduled).toInstant();
    }

    private void recoverUnqueued(){
        if(startAt==null) return;
        for(var recipient:recipients.keySet()){
            var rows=db.queryForList("""
                select n.id,n.created_at from notification n
                where n.recipient_id=? and n.type='OVERDUE' and n.created_at>=?
                and not exists(select 1 from zalo_delivery d where d.notification_id=n.id and d.recipient_id=n.recipient_id)
                order by n.created_at,n.id limit 25
                """,recipient,java.sql.Timestamp.from(startAt));
            for(var row:rows) db.update("""
                insert into zalo_delivery(id,notification_id,recipient_id,next_run_at) values(?,?,?,?)
                on conflict(notification_id,recipient_id) do nothing
                """,UUID.randomUUID(),row.get("id"),recipient,
                    java.sql.Timestamp.from(nextSend(((java.sql.Timestamp)row.get("created_at")).toInstant(),sendTime,sendZone)));
        }
    }

    @Scheduled(fixedDelayString="${DRS_ZALO_SEND_DELAY_MS:10000}",initialDelay=15000)
    public void tick(){
        if(!enabled) return;
        recoverUnqueued();
        // A stopped sender may already have delivered the message. Never resend automatically.
        db.update("update zalo_delivery set status='UNKNOWN',last_error='SENDER_INTERRUPTED',updated_at=now() where status='SENDING' and started_at<now()-interval '60 seconds'");
        var claims=db.queryForList("""
            with candidate as (
              select id from zalo_delivery where status in ('PENDING','RETRY') and next_run_at<=now()
              order by next_run_at,id limit 1 for update skip locked
            )
            update zalo_delivery d set status='SENDING',attempts=attempts+1,started_at=now(),updated_at=now()
            from candidate c where d.id=c.id returning d.id,d.notification_id,d.recipient_id,d.attempts
            """);
        if(claims.isEmpty()) return;
        var claim=claims.getFirst();
        UUID id=(UUID)claim.get("id"),recipient=(UUID)claim.get("recipient_id");
        ZaloBot.Result result;
        try {
            String chatId=recipients.get(recipient);
            boolean active=false;
            for(var director:remote.directors()) if(recipient.toString().equals(director.path("id").asText())) active=true;
            if(chatId==null || !active) result=new ZaloBot.Result("FAILED",null,"RECIPIENT_UNAVAILABLE");
            else {
                var notice=db.queryForMap("select payload::text,created_at from notification where id=? and recipient_id=? and type='OVERDUE'",claim.get("notification_id"),recipient);
                var payload=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree((String)notice.get("payload"));
                if(payload.path("employeeName").asText().isBlank()) payload.put("employeeName",remote.employeeName(payload.path("employeeId").asText()));
                if(!payload.hasNonNull("deadline")){
                    var snapshot=remote.progress("/internal/v1/progress/overdue?asOf="+((java.sql.Timestamp)notice.get("created_at")).toInstant());
                    for(var item:snapshot.path("items")){
                        if(item.path("scheduleId").equals(payload.path("scheduleId")) && item.path("stepNo").equals(payload.path("stepNo"))
                                && item.path("scope").equals(payload.path("scope")) && item.path("employeeId").equals(payload.path("employeeId")))
                            payload.set("deadline",item.path("deadline"));
                    }
                    if(!payload.hasNonNull("deadline")) throw new IllegalStateException("Historical deadline unavailable");
                }
                result=bot.send(chatId,ZaloBot.text(payload));
            }
        } catch(IllegalArgumentException e){result=new ZaloBot.Result("FAILED",null,"INVALID_ALERT");}
        catch(Exception e){result=new ZaloBot.Result("RETRY",null,"DEPENDENCY_UNAVAILABLE");}
        int attempts=((Number)claim.get("attempts")).intValue();
        // Connection failures remain durable and retry at a capped interval, including after restarts.
        int delay=(int)Math.min(3600,30L*(1L<<Math.min(attempts,7)));
        db.update("""
            update zalo_delivery set status=?,message_id=?,last_error=?,next_run_at=now()+?*interval '1 second',updated_at=now()
            where id=? and status='SENDING'
            """,result.status(),result.messageId(),result.error(),delay,id);
    }
}
