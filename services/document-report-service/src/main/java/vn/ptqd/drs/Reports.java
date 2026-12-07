package vn.ptqd.drs;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import static vn.ptqd.drs.Remote.error;

@Service
class Reports {
    final Jobs jobs;final Remote remote;final JdbcTemplate db;
    private final ZaloDelivery zalo;
    final ZoneId zone; final LocalTime cutoffTime; final int periodDays;
    Reports(Jobs jobs,JdbcTemplate db,Remote remote,ZaloDelivery zalo,@Value("${DRS_REPORT_ZONE:Asia/Ho_Chi_Minh}") String zone,
            @Value("${DRS_REPORT_CUTOFF:17:00}") String cutoff,@Value("${DRS_REPORT_PERIOD_DAYS:7}") int days){
        this.jobs=jobs;this.db=db;this.remote=remote;this.zalo=zalo;this.zone=ZoneId.of(zone);cutoffTime=LocalTime.parse(cutoff);periodDays=days;
        if(days<=0 || days>31)throw new IllegalArgumentException("Invalid report period");
    }
    UUID director(String bearer){return remote.actor(bearer,"DIRECTOR");}
    Remote.Actor anyUser(String bearer){return remote.verified(bearer,Set.of("DIRECTOR","EMPLOYEE"));}
    @Transactional
    void syncScheduleDecisions(UUID employeeId){
        var res=remote.progress("/internal/v1/schedules/decisions?employeeId="+employeeId);
        for(var item:res.path("items")){
            String scheduleId=item.path("scheduleId").asText();
            long version=item.path("version").asLong();
            String status=item.path("status").asText();
            String type="APPROVED".equals(status)?"SCHEDULE_APPROVED":"SCHEDULE_REJECTED";
            String key="schedule/"+scheduleId+"/v"+version;
            var payload=new LinkedHashMap<String,Object>();
            payload.put("scheduleId",scheduleId);
            payload.put("projectId",item.path("projectId").asText());
            payload.put("projectName",item.path("projectName").asText());
            payload.put("projectCode",item.path("projectCode").asText(""));
            payload.put("revision",item.path("revision").asInt());
            payload.put("version",version);
            payload.put("status",status);
            if(!item.path("rejectionReason").isMissingNode() && !item.path("rejectionReason").isNull()){
                payload.put("rejectionReason",item.path("rejectionReason").asText());
            }
            String decidedAt=item.path("decidedAt").isNull()?null:item.path("decidedAt").asText(null);
            db.update("""
                    insert into notification(id,recipient_id,notification_key,type,report_id,payload,created_at,delivery_status)
                    values(?,?,?,?,null,?::jsonb,coalesce(?::timestamptz,now()),'DELIVERED')
                    on conflict(recipient_id,notification_key) do nothing
                    """,UUID.randomUUID(),employeeId,key,type,jobs.encode(payload),decidedAt);
        }
    }
    static ZonedDateTime latestCutoff(ZonedDateTime now,LocalTime time){
        var cutoff=now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.THURSDAY)).atTime(time).atZone(now.getZone());
        return cutoff.isAfter(now)?cutoff.minusWeeks(1):cutoff;
    }
    @Scheduled(fixedDelayString="${DRS_SCAN_MS:60000}",initialDelayString="${DRS_SCAN_INITIAL_MS:5000}")
    @Transactional
    public void tick(){
        var now=Instant.now();var instant=now.truncatedTo(java.time.temporal.ChronoUnit.MINUTES);
        var lastScan=db.queryForObject("select max((payload->>'asOf')::timestamptz) from job where job_type='OVERDUE'",java.sql.Timestamp.class);
        var scan=lastScan==null?instant:lastScan.toInstant().plusSeconds(60);
        // Bound catch-up work per tick while preserving each missed snapshot after downtime.
        for(int count=0;count<120 && !scan.isAfter(instant);count++,scan=scan.plusSeconds(60))
            jobs.add("overdue/"+scan,"OVERDUE",Map.of("asOf",scan.toString()));
        var cutoff=latestCutoff(now.atZone(zone),cutoffTime);
        var previous=db.queryForObject("select max((payload->>'cutoff')::timestamptz) from job where job_type='WEEKLY'",java.sql.Timestamp.class);
        var start=previous==null?cutoff:previous.toInstant().atZone(zone).plusWeeks(1).with(cutoffTime);
        for(var d=start;!d.isAfter(cutoff);d=d.plusWeeks(1)){
            var period=d.toLocalDate().toString();jobs.add("weekly/"+period,"WEEKLY",Map.of("period",period,"from",d.minusDays(periodDays).toInstant().toString(),
                    "cutoff",d.toInstant().toString(),"zone",zone.getId()));
        }
    }
    List<UUID> directors(){
        var list=remote.directors();
        if(list==null || !list.isArray())throw new IllegalStateException("Invalid director response");
        List<UUID> ids=new ArrayList<>();
        for(var d:list)ids.add(UUID.fromString(d.path("id").asText()));
        return ids;
    }
    Runnable weekly(JsonNode p){
        String from=p.path("from").asText(),end=p.path("cutoff").asText();
        var snapshot=remote.progress("/internal/v1/progress/weekly-snapshot?periodStart="+from+"&periodEnd="+end+"&cutoff="+end);
        if(!snapshot.path("projects").isArray() || !OffsetDateTime.parse(snapshot.path("asOf").asText()).toInstant().equals(Instant.parse(end)))
            throw new IllegalStateException("Snapshot cutoff mismatch");
        var recipients=directors();
        var period=p.path("period").asText();
        return ()->{
            var created=db.query("""
                    insert into weekly_report(id,period_key,period_start,period_end,cutoff_at,formula_version,snapshot)
                    values(?,?,?::timestamptz,?::timestamptz,?::timestamptz,?,?::jsonb)
                    on conflict(period_key) do nothing returning id
                    """,(rs,i)->rs.getObject(1,UUID.class),UUID.randomUUID(),period,from,end,end,
                    snapshot.path("formulaVersion").asText(snapshot.path("formulaStatus").asText("UNDEFINED")),jobs.encode(snapshot));
            if(created.isEmpty())return;
            UUID report=created.getFirst();
            for(var user:recipients)notice(user,"report/"+period,"WEEKLY",report,Map.of("reportId",report,"periodKey",period,"cutoffAt",end,"timeZone",p.path("zone").asText()));
        };
    }
    Runnable overdue(JsonNode p){
        String asOf=p.path("asOf").asText();
        var page=remote.progress("/internal/v1/progress/overdue?asOf="+asOf);
        if(!page.path("items").isArray())throw new IllegalStateException("Invalid overdue source");
        var events=new LinkedHashMap<String,JsonNode>();
        var names=new HashMap<String,String>();
        for(var item:page.path("items")){
            if(!item.path("overdue").asBoolean() || item.path("total").asLong()<=0)continue;
            for(String field:List.of("scheduleId","stepNo","scope","employeeId"))if(!item.hasNonNull(field))throw new IllegalStateException("Missing event identity");
            String key="overdue/"+item.path("scheduleId").asText()+"/"+item.path("stepNo").asInt()+"/"+item.get("scope")+"/"+item.path("employeeId").asText();
            if(zalo.enabled()) ((com.fasterxml.jackson.databind.node.ObjectNode)item).put("employeeName",
                    names.computeIfAbsent(item.path("employeeId").asText(),remote::employeeName));
            events.put(key,item);
        }
        var recipients=events.isEmpty()?List.<UUID>of():directors();
        return ()->{for(var entry:events.entrySet())for(var user:recipients)notice(user,entry.getKey(),"OVERDUE",null,entry.getValue());};
    }
    private void notice(UUID user,String key,String type,UUID report,Object payload){
        var ids=db.query("""
                insert into notification(id,recipient_id,notification_key,type,report_id,payload,delivery_status)
                values(?,?,?,?,?,?::jsonb,'DELIVERED') on conflict(recipient_id,notification_key) do nothing
                returning id
                """,(rs,i)->rs.getObject(1,UUID.class),UUID.randomUUID(),user,key,type,report,jobs.encode(payload));
        if("OVERDUE".equals(type)) for(var id:ids) zalo.enqueue(id,user);
    }
    Map<String,Object> page(UUID user,boolean notices,boolean unread,int page,int size,LocalDate from,LocalDate to){
        int offset=Imports.offset(page,size);
        var args=new ArrayList<Object>();args.add(user);
        String select,filter;
        if(notices){
            select="select jsonb_build_object('id',id,'type',type,'payload',payload,'createdAt',created_at,'readAt',read_at,'deliveryStatus',delivery_status)::text";
            filter=" from notification where recipient_id=?"+(unread?" and read_at is null":"");
        }else{
            select="select jsonb_build_object('id',id,'periodKey',period_key,'cutoffAt',cutoff_at,'formulaVersion',formula_version)::text";
            filter=" from weekly_report w where exists(select 1 from notification n where n.report_id=w.id and n.recipient_id=?)";
            if(from!=null){filter+=" and cutoff_at>=?::timestamptz";args.add(from.atStartOfDay(zone).toInstant().toString());}
            if(to!=null){filter+=" and cutoff_at<?::timestamptz";args.add(to.plusDays(1).atStartOfDay(zone).toInstant().toString());}
        }
        long total=db.queryForObject("select count(*)"+filter,Long.class,args.toArray());
        args.add(size);args.add(offset);
        var items=db.query(select+filter+" order by created_at desc,id limit ? offset ?",(r,i)->jobs.decode(r.getString(1)),args.toArray());
        return Map.of("items",items,"page",page,"size",size,"total",total);
    }
    Map<String,Object> read(UUID user,UUID id){
        return db.query("update notification set read_at=coalesce(read_at,now()) where id=? and recipient_id=? returning id,read_at",
                (r,i)->Map.<String,Object>of("id",id,"readAt",r.getTimestamp(2).toInstant()),id,user).stream().findFirst().orElseThrow(()->error(404,"Không tìm thấy thông báo"));
    }
    Object detail(UUID user,UUID id){
        return db.query("""
                select jsonb_build_object('id',id,'periodKey',period_key,'cutoffAt',cutoff_at,'periodStart',period_start,'periodEnd',period_end,'snapshot',snapshot,'formulaVersion',formula_version)::text
                from weekly_report w where w.id=? and exists(select 1 from notification n where n.recipient_id=? and n.report_id=w.id)
                """,(r,i)->jobs.decode(r.getString(1)),id,user).stream().findFirst().orElseThrow(()->error(404,"Không tìm thấy báo cáo"));
    }
}
